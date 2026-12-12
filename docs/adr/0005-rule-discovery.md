# ADR 0005 — Rule discovery without Spring annotations in the domain

## Context
Rules must be discovered and matched to `rule_definition` rows by `RuleId`. The guide offered two
options: mark each rule `@Component` (one permitted Spring annotation in the domain), or keep the
domain annotation-free via a catalog.

## Decision
Annotation-free: rule classes in `domain.rules` are plain final classes with zero third-party
imports. `config.RuleEngineConfig` instantiates the 8 rules as `FraudRule` beans; `RuleRegistry`
matches beans to definitions by `RuleId`. A definition with no bean is skipped (logged in config);
a bean with no definition is disabled by default — the database is the source of truth, so a newly
deployed rule cannot fire before it is seeded/enabled.

## Consequences
`domain` keeps its §3.1 purity (only `java.*`), the Phase-5 purity grep passes without exceptions,
and adding a ninth rule is: write the class, register the bean in one place, seed a definition row.
