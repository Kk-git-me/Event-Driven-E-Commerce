# ADR 001: Java 25 Toolchain with Java 21 Bytecode Target

## Context
The project mission specifies building on OpenJDK 25 LTS with stable Spring Boot 3.4.3. During component scanning on Java 25 runtime, Spring Framework 6.2.3 ASM ClassReader threw `IllegalArgumentException: Unsupported class file major version 69` when parsing class bytecode compiled targeting version 69.

## Decision
Run the build and container runtimes on OpenJDK 25 LTS (`25.0.5.1+2-LTS`), while setting `<maven.compiler.release>21</maven.compiler.release>`.

## Consequences
- Produces Java 21 bytecode (version 65), which Spring Framework 6.2.3 ASM parser can analyze seamlessly.
- Allows taking advantage of Java 25 runtime optimizations, Garbage Collector improvements, and modern JVM tooling while maintaining 100% framework stability.
