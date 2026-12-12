import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Random;
import java.util.UUID;

/**
 * Standalone (no Spring) producer of synthetic categorized transaction events
 * for topic {@code fraud.transactions.categorized.v1} (dev-guide §5.3).
 *
 * <p>Events are keyed by {@code customerId} — load-bearing for per-customer
 * ordering — and amounts are JSON strings, never numbers.
 *
 * <p>Usage (see README.md in this directory for the classpath recipe):
 * <pre>
 *   java MockProducerMain [--bootstrap=host:19092] [--topic=...] [--rate=10]
 *                         [--duration-seconds=60] [--customers=50] [--seed=42]
 *                         [--patterns=true]
 * </pre>
 * Every flag also honours an environment variable ({@code KAFKA_BOOTSTRAP_SERVERS},
 * {@code MOCK_TOPIC}, {@code MOCK_RATE}, {@code MOCK_DURATION_SECONDS},
 * {@code MOCK_CUSTOMERS}, {@code MOCK_SEED}, {@code MOCK_PATTERNS}).
 * CLI flags win over env vars. {@code --duration-seconds=0} runs until killed.
 *
 * <p>With patterns enabled, fraud scenarios are injected periodically:
 * <ul>
 *   <li><b>velocity burst</b> — 8 small transactions for one customer within 2 minutes;</li>
 *   <li><b>impossible travel</b> — ZA then US transactions minutes apart;</li>
 *   <li><b>structuring</b> — repeated amounts just under 25000 ZAR.</li>
 * </ul>
 */
public final class MockProducerMain {

    private static final String[] CATEGORIES = {
            "GROCERIES", "FUEL", "TRAVEL", "ENTERTAINMENT", "UTILITIES",
            "HEALTHCARE", "TRANSFER", "CASH_WITHDRAWAL", "OTHER"};
    private static final String[] CHANNELS = {
            "CARD_PRESENT", "CARD_NOT_PRESENT", "ONLINE_TRANSFER", "ATM", "MOBILE_WALLET", "RECURRING"};
    private static final String[] COUNTRIES = {"ZA", "ZA", "ZA", "US", "GB", "DE"};
    private static final String[] MCC_BY_CATEGORY = {
            "5411", "5541", "4511", "5812", "4900", "8011", "6012", "6011", "5999"};

    private final Properties props;
    private final String topic;
    private final int ratePerSecond;
    private final long durationSeconds;
    private final int customerCount;
    private final boolean patterns;
    private final Random random;

    private long sent;

    public MockProducerMain(Properties props) {
        this.props = props;
        this.topic = props.getProperty("topic", "fraud.transactions.categorized.v1");
        this.ratePerSecond = Integer.parseInt(props.getProperty("rate", "10"));
        this.durationSeconds = Long.parseLong(props.getProperty("duration-seconds", "0"));
        this.customerCount = Integer.parseInt(props.getProperty("customers", "50"));
        this.patterns = Boolean.parseBoolean(props.getProperty("patterns", "true"));
        this.random = new Random(Long.parseLong(props.getProperty("seed", "42")));
    }

    public static void main(String[] args) throws Exception {
        var props = parseArgs(args);
        var producer = new MockProducerMain(props);
        producer.run();
    }

    static Properties parseArgs(String[] args) {
        var props = new Properties();
        props.setProperty("bootstrap", env("KAFKA_BOOTSTRAP_SERVERS", "localhost:19092"));
        props.setProperty("topic", env("MOCK_TOPIC", "fraud.transactions.categorized.v1"));
        props.setProperty("rate", env("MOCK_RATE", "10"));
        props.setProperty("duration-seconds", env("MOCK_DURATION_SECONDS", "0"));
        props.setProperty("customers", env("MOCK_CUSTOMERS", "50"));
        props.setProperty("seed", env("MOCK_SEED", "42"));
        props.setProperty("patterns", env("MOCK_PATTERNS", "true"));
        for (String arg : args) {
            if (!arg.startsWith("--") || !arg.contains("=")) {
                throw new IllegalArgumentException("expected --key=value, got: " + arg);
            }
            int eq = arg.indexOf('=');
            props.setProperty(arg.substring(2, eq), arg.substring(eq + 1));
        }
        return props;
    }

    private static String env(String name, String fallback) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? fallback : v;
    }

    public void run() throws Exception {
        var config = new Properties();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, props.getProperty("bootstrap"));
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, "true");

        long periodMs = ratePerSecond > 0 ? 1000L / ratePerSecond : 1000L;
        long deadline = durationSeconds > 0
                ? System.currentTimeMillis() + durationSeconds * 1000L : Long.MAX_VALUE;
        long tick = 0;

        try (var producer = new KafkaProducer<String, String>(config)) {
            System.out.printf("producing to %s via %s at ~%d/s for %s%n",
                    topic, props.getProperty("bootstrap"), ratePerSecond,
                    durationSeconds > 0 ? durationSeconds + "s" : "until killed");
            while (System.currentTimeMillis() < deadline) {
                var events = new ArrayList<String[]>();
                if (patterns && tick > 0 && tick % 200 == 0) {
                    events.addAll(injectedPattern(tick / 200));
                } else {
                    events.add(randomEvent(Instant.now(), randomCustomer(), randomCountry(), null, null));
                }
                for (String[] e : events) {
                    producer.send(new ProducerRecord<>(topic, e[0], e[1]));
                    sent++;
                }
                producer.flush();
                if (tick % 500 == 0) {
                    System.out.printf("sent=%d%n", sent);
                }
                tick++;
                Thread.sleep(periodMs);
            }
        }
        System.out.printf("done, sent=%d%n", sent);
    }

    /** Rotates through the injected fraud patterns; each is a burst for one customer. */
    private List<String[]> injectedPattern(long round) {
        var customer = randomCustomer();
        var now = Instant.now();
        var out = new ArrayList<String[]>();
        switch ((int) (round % 3)) {
            case 0 -> { // velocity burst: 8 txns within 2 minutes
                System.out.println("INJECT velocity burst for " + customer);
                for (int i = 0; i < 8; i++) {
                    out.add(randomEvent(now.plusSeconds(i * 15L), customer, "ZA", "99.0000", "GROCERIES"));
                }
            }
            case 1 -> { // impossible travel: ZA then US 10 minutes later
                System.out.println("INJECT impossible travel for " + customer);
                out.add(randomEvent(now, customer, "ZA", "450.0000", "TRAVEL"));
                out.add(randomEvent(now.plusSeconds(600), customer, "US", "1250.0000", "TRAVEL"));
            }
            default -> { // structuring: just under the 25000 reporting threshold
                System.out.println("INJECT structuring for " + customer);
                for (int i = 0; i < 4; i++) {
                    out.add(randomEvent(now.plusSeconds(i * 3600L), customer, "ZA",
                            (24000 + random.nextInt(900)) + ".0000", "TRANSFER"));
                }
            }
        }
        return out;
    }

    /** @return {customerId (record key), json payload} */
    private String[] randomEvent(Instant occurredAt, String customerId, String country,
                                 String amountOverride, String categoryOverride) {
        int catIdx = categoryOverride == null
                ? random.nextInt(CATEGORIES.length)
                : indexOf(CATEGORIES, categoryOverride);
        if (catIdx < 0) catIdx = 0;
        String amount = amountOverride != null ? amountOverride
                : String.format("%d.%04d", 5 + random.nextInt(20000), random.nextInt(10000));
        String json = "{"
                + "\"eventId\":\"" + UUID.randomUUID() + "\","
                + "\"schemaVersion\":1,"
                + "\"transactionId\":\"" + UUID.randomUUID() + "\","
                + "\"externalId\":\"TXN-MOCK-" + UUID.randomUUID() + "\","
                + "\"customerId\":\"" + customerId + "\","
                + "\"amount\":\"" + amount + "\","
                + "\"currency\":\"ZAR\","
                + "\"merchantId\":\"MER-" + (1000 + random.nextInt(9000)) + "\","
                + "\"merchantCategoryCode\":\"" + MCC_BY_CATEGORY[catIdx] + "\","
                + "\"country\":\"" + country + "\","
                + "\"channel\":\"" + CHANNELS[random.nextInt(CHANNELS.length)] + "\","
                + "\"deviceId\":\"dev-mock-" + random.nextInt(10000) + "\","
                + "\"category\":\"" + CATEGORIES[catIdx] + "\","
                + "\"occurredAt\":\"" + occurredAt + "\""
                + "}";
        return new String[]{customerId, json};
    }

    private String randomCustomer() {
        return String.format("CUST-%05d", random.nextInt(customerCount));
    }

    private String randomCountry() {
        return COUNTRIES[random.nextInt(COUNTRIES.length)];
    }

    private static int indexOf(String[] values, String target) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(target)) return i;
        }
        return -1;
    }
}
