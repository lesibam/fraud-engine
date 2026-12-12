# Mock producer

Standalone plain-Java producer (no Spring) of categorized transaction events for
`fraud.transactions.categorized.v1`, keyed by `customerId`, amounts as JSON strings.
See the Javadoc in `MockProducerMain.java` for flags/env vars and the injected
velocity-burst / impossible-travel / structuring patterns.

## Compile & run

The tool is intentionally outside the Maven build; it only needs `kafka-clients`
(already a transitive compile dependency of `spring-boot-starter-kafka`, so the jars
are in `~/.m2` after any `mvn` run):

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
export PATH=$JAVA_HOME/bin:$PATH
cd tools/mock-producer

# 1. Build a classpath containing kafka-clients (+ its deps) from the local repo
mvn -q -f ../../pom.xml dependency:build-classpath -Dmdep.outputFile=/tmp/cp.txt
CP=$(cat /tmp/cp.txt)

# 2. Compile and run
javac -cp "$CP" MockProducerMain.java
java -cp ".:$CP" MockProducerMain \
  --bootstrap=localhost:19092 --rate=10 --duration-seconds=60 --customers=50
```

Or simply use the bundled script, which does steps 1–2:

```bash
./run.sh --bootstrap=localhost:19092 --rate=20 --duration-seconds=30
```

Config: `--bootstrap`, `--topic`, `--rate` (events/s, approx), `--duration-seconds`
(0 = until killed), `--customers`, `--seed`, `--patterns=true|false`.
Env equivalents: `KAFKA_BOOTSTRAP_SERVERS`, `MOCK_TOPIC`, `MOCK_RATE`,
`MOCK_DURATION_SECONDS`, `MOCK_CUSTOMERS`, `MOCK_SEED`, `MOCK_PATTERNS`.
