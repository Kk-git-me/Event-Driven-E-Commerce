package com.ecommerce.observability;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Wraps application DataSource instances to record monotonic query execution duration,
 * slow-query warnings, JDBC batch sizes, and SQL failures without modifying transactions or exposing bind values.
 */
public class DataSourceLoggingPostProcessor implements BeanPostProcessor {

    private static final Logger log = LoggerFactory.getLogger(DataSourceLoggingPostProcessor.class);

    private final Environment environment;

    public DataSourceLoggingPostProcessor(Environment environment) {
        this.environment = environment;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        boolean enabled = environment.getProperty("observability.enabled", Boolean.class, true);
        boolean sqlDurationEnabled = environment.getProperty("observability.sql-duration-logging-enabled", Boolean.class, true);
        if (!enabled || !sqlDurationEnabled) {
            return bean;
        }
        if (bean instanceof DataSource dataSource && !(bean instanceof ObservedDataSource)) {
            return wrapDataSource(dataSource);
        }
        return bean;
    }

    private DataSource wrapDataSource(DataSource delegate) {
        ClassLoader classLoader = DataSourceLoggingPostProcessor.class.getClassLoader();
        return (DataSource) Proxy.newProxyInstance(
                classLoader,
                new Class<?>[]{DataSource.class, ObservedDataSource.class},
                (proxy, method, args) -> {
                    Object result = invokeUnwrapped(delegate, method, args);
                    if ("getConnection".equals(method.getName()) && result instanceof Connection connection) {
                        String dbSystem = detectDbSystem(connection);
                        return wrapConnection(connection, dbSystem);
                    }
                    return result;
                }
        );
    }

    private Connection wrapConnection(Connection delegate, String dbSystem) {
        return (Connection) Proxy.newProxyInstance(
                DataSourceLoggingPostProcessor.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    Object result = invokeUnwrapped(delegate, method, args);
                    String name = method.getName();
                    if ("prepareStatement".equals(name) && result instanceof PreparedStatement ps) {
                        String sql = args != null && args.length > 0 && args[0] instanceof String s ? s : null;
                        return wrapStatement(ps, PreparedStatement.class, dbSystem, sql);
                    }
                    if ("prepareCall".equals(name) && result instanceof CallableStatement cs) {
                        String sql = args != null && args.length > 0 && args[0] instanceof String s ? s : null;
                        return wrapStatement(cs, CallableStatement.class, dbSystem, sql);
                    }
                    if ("createStatement".equals(name) && result instanceof Statement st) {
                        return wrapStatement(st, Statement.class, dbSystem, null);
                    }
                    return result;
                }
        );
    }

    private <T extends Statement> T wrapStatement(T delegate, Class<T> iface, String dbSystem, String preparedSql) {
        final int[] batchCounter = new int[]{0};
        final String[] lastSql = new String[]{preparedSql};
        final Map<Integer, String> currentParams = new TreeMap<>();
        final List<Map<Integer, String>> batchParams = new ArrayList<>();

        Object proxy = Proxy.newProxyInstance(
                DataSourceLoggingPostProcessor.class.getClassLoader(),
                new Class<?>[]{iface},
                (p, method, args) -> {
                    String name = method.getName();
                    boolean captureBindings = environment.getProperty("observability.log-sql-with-bindings", Boolean.class, false);

                    if ("clearParameters".equals(name)) {
                        currentParams.clear();
                        return invokeUnwrapped(delegate, method, args);
                    }
                    if (captureBindings && isParameterSetter(name, args)) {
                        Integer idx = (Integer) args[0];
                        currentParams.put(idx, formatBindArg(name, args));
                        return invokeUnwrapped(delegate, method, args);
                    }
                    if ("addBatch".equals(name)) {
                        batchCounter[0]++;
                        if (args != null && args.length > 0 && args[0] instanceof String s) {
                            lastSql[0] = s;
                        }
                        if (captureBindings && batchParams.size() < 20) {
                            batchParams.add(new TreeMap<>(currentParams));
                        }
                        return invokeUnwrapped(delegate, method, args);
                    }
                    if ("clearBatch".equals(name)) {
                        batchCounter[0] = 0;
                        batchParams.clear();
                        return invokeUnwrapped(delegate, method, args);
                    }
                    if (isExecuteMethod(name)) {
                        String sqlText = lastSql[0];
                        if (args != null && args.length > 0 && args[0] instanceof String s) {
                            sqlText = s;
                        }
                        boolean isBatch = name.contains("Batch");
                        int batchSize = isBatch ? batchCounter[0] : 0;
                        String operation = classifySql(sqlText, isBatch);
                        String renderedSql = resolveRenderedSql(captureBindings, sqlText, isBatch, currentParams, batchParams);
                        long startNanos = System.nanoTime();
                        try {
                            Object res = invokeUnwrapped(delegate, method, args);
                            if (isBatch) {
                                batchCounter[0] = 0;
                                batchParams.clear();
                            }
                            recordExecution(dbSystem, operation, sqlText, renderedSql, batchSize, startNanos, null);
                            return res;
                        } catch (Throwable ex) {
                            recordExecution(dbSystem, operation, sqlText, renderedSql, batchSize, startNanos, ex);
                            throw ex;
                        }
                    }
                    return invokeUnwrapped(delegate, method, args);
                }
        );
        return iface.cast(proxy);
    }

    private void recordExecution(String dbSystem,
                                 String operation,
                                 String sqlText,
                                 String renderedSql,
                                 int batchSize,
                                 long startNanos,
                                 Throwable error) {
        double durationMs = ObservabilityMdc.elapsedMs(startNanos);
        String formattedDuration = ObservabilityMdc.formatElapsedMs(startNanos);
        long slowThresholdMs = environment.getProperty("observability.slow-sql-threshold-ms", Long.class, 200L);
        boolean slow = error == null && durationMs >= slowThresholdMs;
        String action = error != null ? "db.query.failed" : (slow ? "db.query.slow" : "db.query.executed");

        Map<String, String> fields = new LinkedHashMap<>();
        fields.put(ObservabilityMdc.EVENT_ACTION, action);
        fields.put(ObservabilityMdc.DURATION_MS, formattedDuration);
        fields.put(ObservabilityMdc.DB_SYSTEM, dbSystem);
        fields.put(ObservabilityMdc.DB_OPERATION, operation);
        if (batchSize > 0) {
            fields.put(ObservabilityMdc.DB_BATCH_SIZE, String.valueOf(batchSize));
        }

        String sqlSuffix = renderedSql != null ? " sql=\"" + renderedSql + "\"" : "";
        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(fields)) {
            if (error != null) {
                if (!ObservabilityMdc.isExceptionLogged(error)) {
                    log.error("SQL execution failed: system={} op={} durationMs={}{}",
                            dbSystem, operation, formattedDuration, sqlSuffix, error);
                    ObservabilityMdc.markExceptionLogged(error);
                }
            } else if (slow) {
                log.warn("Slow SQL query detected: system={} op={} durationMs={} thresholdMs={} batchSize={}{}",
                        dbSystem, operation, formattedDuration, slowThresholdMs, batchSize, sqlSuffix);
            } else if ("DDL".equals(operation)) {
                log.info("SQL DDL executed: system={} statement=\"{}\" durationMs={}",
                        dbSystem, summarizeDdl(sqlText), formattedDuration);
            } else if (log.isDebugEnabled()) {
                if (batchSize > 0) {
                    log.debug("SQL batch executed: system={} op={} batchSize={} durationMs={}{}",
                            dbSystem, operation, batchSize, formattedDuration, sqlSuffix);
                } else {
                    log.debug("SQL query executed: system={} op={} durationMs={}{}",
                            dbSystem, operation, formattedDuration, sqlSuffix);
                }
            }
        }
    }

    private static boolean isParameterSetter(String methodName, Object[] args) {
        return methodName.startsWith("set")
                && args != null
                && args.length >= 2
                && args[0] instanceof Integer;
    }

    private static String formatBindArg(String methodName, Object[] args) {
        if ("setNull".equals(methodName)) {
            return "NULL";
        }
        Object value = args[1];
        if (value == null) {
            return "NULL";
        }
        if (value instanceof byte[] bytes) {
            return "'<byte[" + bytes.length + "]>'";
        }
        if (methodName.contains("Stream") || methodName.contains("Blob") || methodName.contains("Clob")) {
            return "'<" + methodName + ">'";
        }
        if (value instanceof Number || value instanceof Boolean) {
            return value.toString();
        }
        String text = String.valueOf(value);
        if (text.length() > 500) {
            text = text.substring(0, 500) + "...";
        }
        return "'" + text.replace("'", "''") + "'";
    }

    private static String resolveRenderedSql(boolean captureBindings,
                                             String sqlText,
                                             boolean isBatch,
                                             Map<Integer, String> currentParams,
                                             List<Map<Integer, String>> batchParams) {
        if (!captureBindings || sqlText == null || sqlText.isBlank()) {
            return null;
        }
        String singleLine = sqlText.replaceAll("\\s+", " ").trim();
        if (!isBatch) {
            return inlineBindValues(singleLine, currentParams);
        }
        if (batchParams.isEmpty()) {
            return inlineBindValues(singleLine, currentParams);
        }
        return inlineBindValues(singleLine, batchParams.get(0));
    }

    static String inlineBindValues(String sql, Map<Integer, String> params) {
        if (sql == null || params == null || params.isEmpty()) {
            return sql;
        }
        StringBuilder sb = new StringBuilder(sql.length() + 64);
        boolean inSingleQuote = false;
        int paramIndex = 1;
        for (int i = 0; i < sql.length(); i++) {
            char c = sql.charAt(i);
            if (c == '\'') {
                sb.append(c);
                if (inSingleQuote && i + 1 < sql.length() && sql.charAt(i + 1) == '\'') {
                    sb.append('\'');
                    i++;
                } else {
                    inSingleQuote = !inSingleQuote;
                }
            } else if (c == '?' && !inSingleQuote) {
                sb.append(params.getOrDefault(paramIndex, "?"));
                paramIndex++;
            } else {
                sb.append(c);
            }
        }
        String result = sb.toString();
        return result.length() > 4000 ? result.substring(0, 4000) + "..." : result;
    }

    private static boolean isExecuteMethod(String name) {
        return "execute".equals(name)
                || "executeQuery".equals(name)
                || "executeUpdate".equals(name)
                || "executeLargeUpdate".equals(name)
                || "executeBatch".equals(name)
                || "executeLargeBatch".equals(name);
    }

    static String classifySql(String sql, boolean isBatch) {
        if (sql == null || sql.isBlank()) {
            return isBatch ? "BATCH" : "SQL";
        }
        String trimmed = stripLeadingComments(sql).toUpperCase(Locale.ROOT);
        if (trimmed.startsWith("SELECT") || trimmed.startsWith("WITH")) return isBatch ? "BATCH_SELECT" : "SELECT";
        if (trimmed.startsWith("INSERT")) return isBatch ? "BATCH_INSERT" : "INSERT";
        if (trimmed.startsWith("UPDATE")) return isBatch ? "BATCH_UPDATE" : "UPDATE";
        if (trimmed.startsWith("DELETE")) return isBatch ? "BATCH_DELETE" : "DELETE";
        if (trimmed.startsWith("CREATE") || trimmed.startsWith("ALTER")
                || trimmed.startsWith("DROP") || trimmed.startsWith("TRUNCATE")) {
            return "DDL";
        }
        if (trimmed.startsWith("CALL") || trimmed.startsWith("{CALL")) return "CALL";
        return isBatch ? "BATCH" : "SQL";
    }

    private static String stripLeadingComments(String sql) {
        String s = sql.trim();
        while (s.startsWith("/*")) {
            int end = s.indexOf("*/");
            if (end < 0) break;
            s = s.substring(end + 2).trim();
        }
        while (s.startsWith("--")) {
            int nl = s.indexOf('\n');
            if (nl < 0) break;
            s = s.substring(nl + 1).trim();
        }
        return s;
    }

    private static String summarizeDdl(String sql) {
        if (sql == null) {
            return "";
        }
        String singleLine = sql.replaceAll("\\s+", " ").trim();
        return singleLine.length() > 160 ? singleLine.substring(0, 160) + "..." : singleLine;
    }

    private static String detectDbSystem(Connection connection) {
        try {
            String product = connection.getMetaData().getDatabaseProductName();
            if (product != null) {
                String lower = product.toLowerCase(Locale.ROOT);
                if (lower.contains("postgres")) return "postgresql";
                if (lower.contains("h2")) return "h2";
                return lower;
            }
        } catch (SQLException ignored) {
        }
        return "sql";
    }

    private static Object invokeUnwrapped(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException ex) {
            throw ex.getTargetException();
        }
    }

    /**
     * Marker interface preventing duplicate DataSource wrapping.
     */
    public interface ObservedDataSource {
    }
}
