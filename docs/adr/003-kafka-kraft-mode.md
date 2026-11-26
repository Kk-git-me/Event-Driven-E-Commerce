# ADR 003: Apache Kafka in KRaft Mode

## Context
Apache Kafka historically required an external Apache ZooKeeper quorum for cluster metadata and controller consensus, increasing operational overhead.

## Decision
Deploy Apache Kafka 3.9 in KRaft (Kafka Raft) metadata mode without ZooKeeper.

## Consequences
- Simplifies docker deployment, container management, and reduces memory footprint.
- Single unified log architecture for metadata and partition replication.
- In KRaft mode, controller listener must bind to non-wildcard host/IP (or `:9093`) rather than `0.0.0.0`.
