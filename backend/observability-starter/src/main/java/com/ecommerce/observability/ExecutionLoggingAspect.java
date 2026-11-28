package com.ecommerce.observability;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

import java.util.Map;

/**
 * Instruments application-owned controllers, services, repositories, and components
 * with DEBUG entry/exit logs, monotonic duration_ms, and single-boundary ERROR logging.
 */
@Aspect
@Order(Ordered.LOWEST_PRECEDENCE - 10)
public class ExecutionLoggingAspect {

    private static final ThreadLocal<Integer> CALL_DEPTH = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<Integer> CONTROLLER_DEPTH = ThreadLocal.withInitial(() -> 0);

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
        Logger targetLog = LoggerFactory.getLogger(targetClass);
        String className = targetClass.getSimpleName();
        String methodName = joinPoint.getSignature().getName();

        boolean isController = isControllerClass(targetClass);
        int depth = CALL_DEPTH.get() + 1;
        CALL_DEPTH.set(depth);
        if (isController) {
            CONTROLLER_DEPTH.set(CONTROLLER_DEPTH.get() + 1);
        }

        long startNanos = System.nanoTime();
        if (targetLog.isDebugEnabled()) {
            try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withAction("function.enter")) {
                targetLog.debug("Entering {}.{}", className, methodName);
            }
        }

        try {
            Object result = joinPoint.proceed();
            if (targetLog.isDebugEnabled()) {
                try (ObservabilityMdc.Scope ignored = ObservabilityMdc.withActionAndDuration("function.exit", startNanos)) {
                    targetLog.debug("Exited {}.{} durationMs={}", className, methodName, ObservabilityMdc.formatElapsedMs(startNanos));
                }
            }
            return result;
        } catch (Throwable ex) {
            boolean insideControllerFlow = CONTROLLER_DEPTH.get() > 0;
            if (depth == 1 && !insideControllerFlow && !ObservabilityMdc.isExceptionLogged(ex)) {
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
        } finally {
            if (isController) {
                int remainingCtrl = CONTROLLER_DEPTH.get() - 1;
                if (remainingCtrl <= 0) {
                    CONTROLLER_DEPTH.remove();
                } else {
                    CONTROLLER_DEPTH.set(remainingCtrl);
                }
            }
            int remaining = depth - 1;
            if (remaining <= 0) {
                CALL_DEPTH.remove();
                if (org.slf4j.MDC.get(ObservabilityMdc.HTTP_METHOD) == null) {
                    ObservabilityMdc.clearLoggedExceptions();
                }
            } else {
                CALL_DEPTH.set(remaining);
            }
        }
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
