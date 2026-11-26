# ADR 007: Spring Cloud Gateway Server MVC (No WebFlux)

## Context
`AGENTS.md` explicitly mandates:
*"Primary implementation choice: Spring MVC (Spring Web), Spring Data JPA, and imperative Spring Kafka. Do not introduce WebFlux unless explicitly requested."*
Traditional Spring Cloud Gateway is reactive and built on Project Reactor / Netty / WebFlux.

## Decision
Use `org.springframework.cloud:spring-cloud-starter-gateway-mvc` (Spring Cloud Gateway Server MVC), which runs on Spring MVC, Tomcat, and imperative Servlet architecture.

## Consequences
- 100% compliance with the Spring MVC imperative architecture mandate.
- Thread-per-request blocking execution model aligned with Spring Security, ThreadLocal, and Spring Data JPA.
- Zero WebFlux or Project Reactor dependencies introduced.
