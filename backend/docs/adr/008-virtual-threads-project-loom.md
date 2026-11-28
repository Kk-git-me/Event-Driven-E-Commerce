# ADR 008: Java Project Loom Virtual Threads (spring.threads.virtual.enabled)

## Context
`AGENTS.md` mandates an imperative Spring MVC, Spring Data JPA, and blocking Servlet architecture, explicitly avoiding reactive frameworks (WebFlux):
*"Primary implementation choice: Spring MVC (Spring Web), Spring Data JPA, and imperative Spring Kafka. Do not introduce WebFlux unless explicitly requested."*

In traditional thread-per-request architectures backed by operating system (platform) threads, high concurrency is constrained by memory consumption (~1MB stack per thread) and context-switching overhead during blocking I/O (PostgreSQL JDBC queries, Redis operations, Kafka network calls).

## Decision
Enable Java 21+ Project Loom Virtual Threads across all microservices using Spring Boot 3.4's configuration:
```yaml
spring:
  threads:
    virtual:
      enabled: true
```

## Consequences
- **High Concurrency without WebFlux**: Embedded Tomcat executes each incoming HTTP request on a lightweight virtual thread (`Executors.newVirtualThreadPerTaskExecutor()`), handling tens of thousands of concurrent connections with negligible memory overhead.
- **Blocking I/O Friendliness**: Blocking JDBC calls, Redis commands, and REST calls automatically unmount the virtual thread from its carrier thread, maximizing CPU core utilization.
- **Imperative Simplicity**: Developers retain the simple, readable imperative programming style (synchronous Spring MVC controllers, Spring Data JPA repositories, standard debugging, and stack traces) without reactive backpressure or complex `Mono`/`Flux` chaining.
- **Framework Integration**: Seamlessly integrates with Spring Security, Servlet Filters, `ThreadLocal` contextual propagation, and Spring Cloud Gateway Server MVC.
