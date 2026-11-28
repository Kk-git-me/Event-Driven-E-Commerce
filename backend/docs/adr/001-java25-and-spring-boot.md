# ADR 001: Java 25 Toolchain and Spring Boot 4.2.0 Compatibility

## Context
The project mission specifies building on OpenJDK 25 LTS with a stable Spring Boot release that officially supports Java 25. Originally on Spring Boot 3.4.3 (Spring Framework 6.2.3), bytecode compilation had to target Java 21 (`release 21`) because Spring Framework 6.2.3 ASM ClassReader did not support Java 25 classfile major version 69.

## Decision
Upgrade to **Spring Boot 4.2.0** (Spring Framework 7.1.0) and **Spring Cloud 2026.0.0** on OpenJDK 25 LTS (`25.0.5.1+2-LTS`), compiling natively with `<maven.compiler.release>25</maven.compiler.release>`.

## Consequences
- Native Java 25 bytecode (major version 69) is parsed seamlessly by Spring Framework 7.1.0.
- Aligns with Spring Boot 4's Jackson 3 (`tools.jackson.*`), Hibernate 7.4, Flyway 12.11, and Tomcat 11 stack while keeping the imperative Spring MVC architecture.
