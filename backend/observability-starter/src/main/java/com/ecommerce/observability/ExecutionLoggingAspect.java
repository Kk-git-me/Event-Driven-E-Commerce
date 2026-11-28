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
 * with DEBUG entry/exit logs, monotonic duration_ms, and single-boundary ERROR logging
 * using Java 25 ScopedValue frames (virtual-thread safe).
 */
@Aspect
@Order(Ordered.LOWEST_PRECEDENCE - 10)
public class ExecutionLoggingAspect {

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
