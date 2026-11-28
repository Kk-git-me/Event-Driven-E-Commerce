# ADR 007: Spring Cloud Gateway Server MVC (No WebFlux)

## Context
`AGENTS.md` explicitly mandates:
*"Primary implementation choice: Spring MVC (Spring Web), Spring Data JPA, and imperative Spring Kafka. Do not introduce WebFlux unless explicitly requested."*
Traditional Spring Cloud Gateway is reactive and built on Project Reactor / Netty / WebFlux.

## Decision
Use `org.springframework.cloud:spring-cloud-starter-gateway-server-webmvc` (Spring Cloud Gateway Server WebMVC 5.1.0 in Spring Cloud 2026.0.0), configured under `spring.cloud.gateway.server.webmvc.routes`, which runs on Spring MVC, Tomcat 11, and imperative Servlet architecture.

## Consequences
- 100% compliance with the Spring MVC imperative architecture mandate.
- Thread-per-request blocking execution model aligned with Spring Security, ThreadLocal, and Spring Data JPA.
- Zero WebFlux or Project Reactor dependencies introduced.
