package com.ecommerce.observability;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Instruments application-owned controllers, services, repositories, and components
 * with DEBUG entry/exit logs, generic operation action & configured MDC parameter binding,
 * monotonic duration_ms, and single-boundary ERROR logging using Java 25 ScopedValue frames.
 */
@Aspect
@Order(Ordered.LOWEST_PRECEDENCE - 10)
public class ExecutionLoggingAspect {

    private static final List<String> ARCHITECTURAL_SUFFIXES = List.of(
            "ServiceImpl", "Impl", "Controller", "Service", "Orchestrator",
            "Repository", "Component", "Listener", "Handler"
    );
    private static final int MAX_MDC_VALUE_LENGTH = 128;

    private record ExecutionFrame(int depth, int controllerDepth) {
        ExecutionFrame next(boolean controller) {
            return new ExecutionFrame(depth + 1, controller ? controllerDepth + 1 : controllerDepth);
        }
    }

    private static final ScopedValue<ExecutionFrame> FRAME = ScopedValue.newInstance();

    private final ObservabilityProperties properties;

    public ExecutionLoggingAspect(ObservabilityProperties properties) {
        this.properties = properties;
    }

    @Pointcut("within(com.ecommerce..*) "
            + "&& !within(com.ecommerce.observability..*) "
            + "&& !within(@org.springframework.context.annotation.Configuration *) "
            + "&& !within(@org.springframework.boot.context.properties.ConfigurationProperties *) "
            + "&& !within(@org.springframework.web.bind.annotation.RestControllerAdvice *) "
            + "&& !within(jakarta.servlet.Filter+) "
            + "&& !within(org.springframework.web.filter.GenericFilterBean+)")
    void applicationPackage() {
    }

    @Pointcut("@within(org.springframework.web.bind.annotation.RestController) "
            + "|| @within(org.springframework.stereotype.Service) "
            + "|| @within(org.springframework.stereotype.Repository) "
            + "|| @within(org.springframework.stereotype.Component) "
            + "|| execution(* com.ecommerce..repository..*Repository+.*(..))")
    void applicationStereotypes() {
    }

    @Pointcut("execution(* java.lang.Object.*(..))")
    void objectMethods() {
    }

    @Around("applicationPackage() && applicationStereotypes() && !objectMethods()")
    public Object logExecution(ProceedingJoinPoint joinPoint) throws Throwable {
        if (!properties.isEnabled() || !properties.isFunctionLoggingEnabled()) {
            return joinPoint.proceed();
        }

        Class<?> targetClass = resolveTargetClass(joinPoint);
        boolean isController = isControllerClass(targetClass);
        ExecutionFrame current = FRAME.isBound() ? FRAME.get() : new ExecutionFrame(0, 0);
        ExecutionFrame next = current.next(isController);

        return ObservabilityMdc.callWithExceptionScope(() ->
                ScopedValue.where(FRAME, next).call(() -> executeLogged(joinPoint, targetClass, next)));
    }

    private Object executeLogged(ProceedingJoinPoint joinPoint,
                                 Class<?> targetClass,
                                 ExecutionFrame frame) throws Throwable {
        Logger targetLog = LoggerFactory.getLogger(targetClass);
        String className = targetClass.getSimpleName();
        String methodName = joinPoint.getSignature().getName();

        long startNanos = System.nanoTime();
        boolean logArgs = properties.isLogFunctionArguments();
        if (targetLog.isDebugEnabled()) {
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("function.enter")) {
                if (logArgs) {
                    targetLog.debug("Entering {}.{} args={}",
                            className, methodName, ObservabilityMdc.summarizeArgs(joinPoint.getArgs()));
                } else {
                    targetLog.debug("Entering {}.{}", className, methodName);
                }
            }
        }

        Map<String, String> operationScope = buildOperationMdcScope(joinPoint, targetClass, methodName);
        if (operationScope.isEmpty()) {
            return invokeAndLogOutcome(joinPoint, targetLog, className, methodName, frame, startNanos, logArgs);
        }
        try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(operationScope)) {
            return invokeAndLogOutcome(joinPoint, targetLog, className, methodName, frame, startNanos, logArgs);
        }
    }

    private Object invokeAndLogOutcome(ProceedingJoinPoint joinPoint,
                                         Logger targetLog,
                                         String className,
                                         String methodName,
                                         ExecutionFrame frame,
                                         long startNanos,
                                         boolean logArgs) throws Throwable {
        try {
            Object result = joinPoint.proceed();
            if (targetLog.isDebugEnabled()) {
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withActionAndDuration("function.exit", startNanos)) {
                    if (logArgs) {
                        targetLog.debug("Exited {}.{} durationMs={} result={}",
                                className, methodName, ObservabilityMdc.formatElapsedMs(startNanos),
                                ObservabilityMdc.summarizeValue(result));
                    } else {
                        targetLog.debug("Exited {}.{} durationMs={}",
                                className, methodName, ObservabilityMdc.formatElapsedMs(startNanos));
                    }
                }
            }
            return result;
        } catch (Throwable ex) {
            boolean insideControllerFlow = frame.controllerDepth() > 0;
            if (frame.depth() == 1 && !insideControllerFlow && !ObservabilityMdc.isExceptionLogged(ex)) {
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withFields(Map.of(
                        ObservabilityMdc.EVENT_ACTION, "function.failed",
                        ObservabilityMdc.DURATION_MS, ObservabilityMdc.formatElapsedMs(startNanos)))) {
                    targetLog.error("Unhandled failure in {}.{} after {} ms",
                            className, methodName, ObservabilityMdc.formatElapsedMs(startNanos), ex);
                    ObservabilityMdc.markExceptionLogged(ex);
                }
            } else if (targetLog.isDebugEnabled()) {
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withActionAndDuration("function.failed", startNanos)) {
                    targetLog.debug("Exited {}.{} with {}: {}", className, methodName, ex.getClass().getSimpleName(), ex.getMessage());
                }
            }
            throw ex;
        }
    }

    private Map<String, String> buildOperationMdcScope(ProceedingJoinPoint joinPoint,
                                                       Class<?> targetClass,
                                                       String methodName) {
        Map<String, String> scope = new LinkedHashMap<>();
        if (properties.isOperationActionEnabled()) {
            scope.put(ObservabilityMdc.EVENT_ACTION, deriveOperationAction(targetClass.getSimpleName(), methodName));
        }
        Map<String, String> mappings = properties.getMdcParameterMappings();
        if (mappings != null && !mappings.isEmpty() && joinPoint.getSignature() instanceof MethodSignature methodSig) {
            String[] paramNames = methodSig.getParameterNames();
            Object[] args = joinPoint.getArgs();
            if (paramNames != null && args != null) {
                int len = Math.min(paramNames.length, args.length);
                for (int i = 0; i < len; i++) {
                    extractArgToMdc(paramNames[i], args[i], mappings, scope);
                }
            }
        }
        return scope;
    }

    private static void extractArgToMdc(String paramName,
                                        Object arg,
                                        Map<String, String> mappings,
                                        Map<String, String> scope) {
        if (arg == null) {
            return;
        }
        if (paramName != null && mappings.containsKey(paramName)) {
            String scalar = asSafeScalar(arg);
            if (scalar != null) {
                scope.putIfAbsent(mappings.get(paramName), scalar);
                return;
            }
        }
        if (!isInspectableObject(arg)) {
            return;
        }
        Class<?> type = arg.getClass();
        if (type.isRecord()) {
            for (RecordComponent component : type.getRecordComponents()) {
                String mdcKey = mappings.get(component.getName());
                if (mdcKey != null && !scope.containsKey(mdcKey)) {
                    try {
                        String scalar = asSafeScalar(component.getAccessor().invoke(arg));
                        if (scalar != null) {
                            scope.put(mdcKey, scalar);
                        }
                    } catch (ReflectiveOperationException ignored) {
                    }
                }
            }
            return;
        }
        for (Map.Entry<String, String> entry : mappings.entrySet()) {
            if (scope.containsKey(entry.getValue())) {
                continue;
            }
            String prop = entry.getKey();
            if (prop == null || prop.isEmpty()) {
                continue;
            }
            String getterName = "get" + Character.toUpperCase(prop.charAt(0)) + prop.substring(1);
            try {
                Method getter = type.getMethod(getterName);
                if (getter.getParameterCount() == 0) {
                    String scalar = asSafeScalar(getter.invoke(arg));
                    if (scalar != null) {
                        scope.put(entry.getValue(), scalar);
                    }
                }
            } catch (ReflectiveOperationException ignored) {
            }
        }
    }

    private static boolean isInspectableObject(Object arg) {
        Class<?> type = arg.getClass();
        if (type.isPrimitive() || type.isEnum() || type.isArray()) {
            return false;
        }
        if (arg instanceof CharSequence || arg instanceof Number || arg instanceof Boolean
                || arg instanceof UUID || arg instanceof Collection<?> || arg instanceof Map<?, ?>) {
            return false;
        }
        Package pkg = type.getPackage();
        String pkgName = pkg != null ? pkg.getName() : "";
        return !pkgName.startsWith("java.") && !pkgName.startsWith("javax.") && !pkgName.startsWith("jakarta.");
    }

    private static String asSafeScalar(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof UUID || value instanceof Number || value instanceof Enum<?> || value instanceof Boolean) {
            return value.toString();
        }
        if (value instanceof CharSequence text) {
            String trimmed = text.toString().trim();
            if (!trimmed.isEmpty() && trimmed.length() <= MAX_MDC_VALUE_LENGTH && !trimmed.contains("\n")) {
                return trimmed;
            }
        }
        return null;
    }

    static String deriveOperationAction(String simpleClassName, String methodName) {
        String base = simpleClassName != null ? simpleClassName : "service";
        for (String suffix : ARCHITECTURAL_SUFFIXES) {
            if (base.endsWith(suffix) && base.length() > suffix.length()) {
                base = base.substring(0, base.length() - suffix.length());
                break;
            }
        }
        return toSnakeCase(base) + "." + toSnakeCase(methodName != null ? methodName : "operation");
    }

    private static String toSnakeCase(String input) {
        if (input == null || input.isBlank()) {
            return "unknown";
        }
        StringBuilder sb = new StringBuilder(input.length() + 4);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (Character.isUpperCase(c)) {
                if (i > 0 && (Character.isLowerCase(input.charAt(i - 1)) || Character.isDigit(input.charAt(i - 1)))) {
                    sb.append('_');
                }
                sb.append(Character.toLowerCase(c));
            } else {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    private static Class<?> resolveTargetClass(ProceedingJoinPoint joinPoint) {
        Object target = joinPoint.getTarget();
        if (target != null) {
            Class<?> ultimate = AopUtils.getTargetClass(target);
            if (!java.lang.reflect.Proxy.isProxyClass(ultimate)) {
                return ultimate;
            }
        }
        return joinPoint.getSignature().getDeclaringType();
    }

    private static boolean isControllerClass(Class<?> targetClass) {
        return targetClass.isAnnotationPresent(org.springframework.web.bind.annotation.RestController.class)
                || targetClass.isAnnotationPresent(org.springframework.stereotype.Controller.class);
    }
}
