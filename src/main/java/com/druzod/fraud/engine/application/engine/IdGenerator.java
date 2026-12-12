package com.druzod.fraud.engine.application.engine;

import java.util.UUID;

/** Generates new identifiers (config supplies a UUIDv7 implementation). Keeps application dependency-free. */
public interface IdGenerator {
    UUID newId();
}
