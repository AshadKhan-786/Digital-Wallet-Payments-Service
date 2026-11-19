import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Closed-loop load test for POST /api/v1/transfers, using only the JDK (no JMeter, k6 or Python).
 *
 * <pre>
 *   java load-test/LoadTest.java [baseUrl] [wallets] [transfers] [concurrency]
 *   java load-test/LoadTest.java http://localhost:8080 200 20000 32
 * </pre>
 *
 * Setup: creates customers and wallets and tops each wallet up by UPI. Then {@code concurrency}
 * workers send transfers between random wallets back to back (each waits for its response before
 * sending the next), after a warm-up that is not measured. Afterwards it checks that no money was
 * created or lost, that retries with the same Idempotency-Key are replayed, and that the ledger is
 * balanced.
 */
public class LoadTest {

    private static final String INITIAL_BALANCE = "100000.00";
    private static final Pattern ID = Pattern.compile("\"id\":(\\d+)");
    private static final Pattern WALLET_ID = Pattern.compile("\"walletId\":(\\d+)");
    private static final Pattern BALANCE = Pattern.compile("\"balance\":(-?[0-9.]+)");

    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final String baseUrl;

    private LoadTest(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public static void main(String[] args) throws Exception {
        String baseUrl = args.length > 0 ? args[0] : "http://localhost:8080";
        int walletCount = args.length > 1 ? Integer.parseInt(args[1]) : 200;
        int transfers = args.length > 2 ? Integer.parseInt(args[2]) : 20_000;
        int concurrency = args.length > 3 ? Integer.parseInt(args[3]) : 32;
        new LoadTest(baseUrl).run(walletCount, transfers, concurrency);
    }

    private void run(int walletCount, int transfers, int concurrency) throws Exception {
        System.out.printf("Target %s | %d wallets | %d transfers | %d concurrent clients | %d CPUs | Java %s%n",
                baseUrl, walletCount, transfers, concurrency, Runtime.getRuntime().availableProcessors(),
                System.getProperty("java.version"));

        long[] owners = new long[walletCount];
        long[] wallets = new long[walletCount];
        String runId = UUID.randomUUID().toString().substring(0, 8);
        for (int i = 0; i < walletCount; i++) {
            owners[i] = extract(ID, post("/api/v1/customers", null, null,
                    "{\"fullName\":\"Load User " + i + "\",\"email\":\"load-" + runId + "-" + i + "@example.com\"}", 201));
            wallets[i] = extract(WALLET_ID, post("/api/v1/wallets", owners[i], null, "{\"currency\":\"INR\"}", 201));
            String topUp = post("/api/v1/payments", owners[i], UUID.randomUUID().toString(),
                    "{\"method\":\"UPI\",\"amount\":" + INITIAL_BALANCE + ",\"currency\":\"INR\",\"destinationWalletId\":"
                            + wallets[i] + ",\"upiId\":\"load" + i + "@okbank\"}", 201);
            if (!topUp.contains("\"SUCCEEDED\"")) {
                throw new IllegalStateException("Top-up failed: " + topUp);
            }
        }
        System.out.println("Setup done: " + walletCount + " wallets funded with " + INITIAL_BALANCE + " each by UPI");

        int warmUp = Math.min(2_000, transfers / 5);
        runTransfers(owners, wallets, warmUp, concurrency, null);

        Map<String, String> sent = new ConcurrentHashMap<>(); // Idempotency-Key -> "userId|body" for the replay check
        long[] latencies = new long[transfers];
        Map<Integer, LongAdder> statuses = new ConcurrentHashMap<>();
        long started = System.nanoTime();
        runTransfers(owners, wallets, transfers, concurrency, (index, status, nanos, key, request) -> {
            latencies[index] = nanos;
            statuses.computeIfAbsent(status, s -> new LongAdder()).increment();
            if (status == 201 && sent.size() < 1_000) {
                sent.put(key, request);
            }
        });
        double seconds = (System.nanoTime() - started) / 1e9;

        Arrays.sort(latencies);
        System.out.println();
        System.out.println("| Metric | Value |");
        System.out.println("|---|---|");
        System.out.printf("| Transfers (measured, after %d warm-up) | %d |%n", warmUp, transfers);
        System.out.printf("| Concurrent clients | %d |%n", concurrency);
        System.out.printf("| Duration | %.1f s |%n", seconds);
        System.out.printf("| Throughput | %.0f transfers/s |%n", transfers / seconds);
        System.out.printf("| Latency p50 | %.1f ms |%n", percentile(latencies, 50));
        System.out.printf("| Latency p95 | %.1f ms |%n", percentile(latencies, 95));
        System.out.printf("| Latency p99 | %.1f ms |%n", percentile(latencies, 99));
        System.out.printf("| Latency max | %.1f ms |%n", latencies[latencies.length - 1] / 1e6);
        System.out.printf("| HTTP status counts | %s |%n", statuses);

        // Retrying a completed request with the same Idempotency-Key must replay it, not move money again.
        int replayed = 0;
        for (Map.Entry<String, String> entry : sent.entrySet()) {
            String[] parts = entry.getValue().split("\\|", 2);
            HttpResponse<String> retry = send("/api/v1/transfers", Long.parseLong(parts[0]), entry.getKey(), parts[1]);
            if (retry.statusCode() == 201 && "true".equals(retry.headers().firstValue("Idempotent-Replayed").orElse(""))) {
                replayed++;
            }
        }
        System.out.printf("| Idempotent retries replayed | %d of %d |%n", replayed, sent.size());

        // Conservation of money: transfers only move money between these wallets.
        double total = 0;
        for (int i = 0; i < walletCount; i++) {
            total += Double.parseDouble(extractText(BALANCE, get("/api/v1/wallets/" + wallets[i], owners[i])));
        }
        System.out.printf("| Sum of wallet balances | %.2f (expected %.2f) |%n", total,
                walletCount * Double.parseDouble(INITIAL_BALANCE));
        String integrity = get("/api/v1/admin/ledger/integrity", null);
        System.out.printf("| Ledger integrity | %s |%n", integrity);
    }

    interface Recorder {
        void record(int index, int status, long nanos, String key, String request);
    }

    private void runTransfers(long[] owners, long[] wallets, int count, int concurrency, Recorder recorder)
            throws InterruptedException {
        AtomicInteger next = new AtomicInteger();
        CountDownLatch done = new CountDownLatch(concurrency);
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        for (int worker = 0; worker < concurrency; worker++) {
            pool.execute(() -> {
                try {
                    ThreadLocalRandom random = ThreadLocalRandom.current();
                    for (int index = next.getAndIncrement(); index < count; index = next.getAndIncrement()) {
                        int from = random.nextInt(wallets.length);
                        int to = (from + 1 + random.nextInt(wallets.length - 1)) % wallets.length;
                        String key = UUID.randomUUID().toString();
                        String body = "{\"fromWalletId\":" + wallets[from] + ",\"toWalletId\":" + wallets[to]
                                + ",\"amount\":1.00,\"currency\":\"INR\"}";
                        long start = System.nanoTime();
                        int status = send("/api/v1/transfers", owners[from], key, body).statusCode();
                        long nanos = System.nanoTime() - start;
                        if (recorder != null) {
                            recorder.record(index, status, nanos, key, owners[from] + "|" + body);
                        }
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                } finally {
                    done.countDown();
                }
            });
        }
        done.await();
        pool.shutdown();
    }

    private String post(String path, Long userId, String idempotencyKey, String body, int expectedStatus) throws Exception {
        HttpResponse<String> response = send(path, userId, idempotencyKey, body);
        if (response.statusCode() != expectedStatus) {
            throw new IllegalStateException(path + " -> " + response.statusCode() + " " + response.body());
        }
        return response.body();
    }

    private HttpResponse<String> send(String path, Long userId, String idempotencyKey, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (userId != null) {
            request.header("X-User-Id", String.valueOf(userId));
        }
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String get(String path, Long userId) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(Duration.ofSeconds(30)).GET();
        if (userId != null) {
            request.header("X-User-Id", String.valueOf(userId));
        }
        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException(path + " -> " + response.statusCode() + " " + response.body());
        }
        return response.body();
    }

    private static long extract(Pattern pattern, String json) {
        return Long.parseLong(extractText(pattern, json));
    }

    private static String extractText(Pattern pattern, String json) {
        Matcher matcher = pattern.matcher(json);
        if (!matcher.find()) {
            throw new IllegalStateException("No " + pattern + " in " + json);
        }
        return matcher.group(1);
    }

    private static double percentile(long[] sortedNanos, int percentile) {
        int index = (int) Math.ceil(percentile / 100.0 * sortedNanos.length) - 1;
        return sortedNanos[Math.max(0, index)] / 1e6;
    }
}
