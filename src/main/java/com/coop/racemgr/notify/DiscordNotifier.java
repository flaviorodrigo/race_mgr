package com.coop.racemgr.notify;

import com.coop.racemgr.utils.RacemgrUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Posts race results and server up/down notices to a Discord channel through a webhook (RM_DISCORD_WEBHOOK_URL).
 * Off unless the variable is set. The URL is a secret, so it only comes from the environment, and only Discord's
 * own webhook addresses are accepted. Sending happens off to the side and can never hold up race processing.
 */
@Component
public class DiscordNotifier {
    private static final Logger logger = LogManager.getLogger(DiscordNotifier.class);
    private static final Set<String> HOSTS = Set.of("discord.com", "ptb.discord.com", "canary.discord.com", "discordapp.com");
    private static final int MAX_NAME = 32;
    private static final int COLOR_RED = 0xff2800;
    private static final int COLOR_AMBER = 0xf59e0b;
    private static final int COLOR_GOLD = 0xf5c518;
    private static final int COLOR_GREEN = 0x2e7d32;
    private static final int COLOR_GREY = 0x757575;

    private final URI webhook;
    private final String publicUrl;
    private final RestClient client = RestClient.builder()
            .requestFactory(factory())
            .build();
    private final ExecutorService sender = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "discord-notifier");
        t.setDaemon(true);
        return t;
    });
    private volatile long lastFailureLog;

    @Autowired
    public DiscordNotifier(@Value("${RM_DISCORD_WEBHOOK_URL:}") String url,
                           @Value("${RM_PUBLIC_URL:}") String publicUrl) {
        this(url, publicUrl, true);
    }

    // Tests point this at a local server
    DiscordNotifier(String url, boolean onlyDiscordHosts) {
        this(url, "", onlyDiscordHosts);
    }

    DiscordNotifier(String url, String publicUrl, boolean onlyDiscordHosts) {
        this.publicUrl = normalizePublicUrl(publicUrl);
        URI parsed = null;
        if (url != null && !url.isBlank()) {
            parsed = parse(url.trim(), onlyDiscordHosts);
            if (parsed == null) {
                logger.warn("RM_DISCORD_WEBHOOK_URL is not a Discord webhook address (https://discord.com/api/webhooks/...), notifications are off.");
            } else if (onlyDiscordHosts) {
                logger.info("Discord notifications enabled.");
            }
        } else if (onlyDiscordHosts) {
            logger.info("RM_DISCORD_WEBHOOK_URL is not set, Discord notifications are off.");
        }
        this.webhook = parsed;
    }

    static URI parse(String url, boolean onlyDiscordHosts) {
        try {
            URI uri = URI.create(url);
            if (onlyDiscordHosts) {
                boolean ok = "https".equals(uri.getScheme()) && uri.getHost() != null
                        && HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT))
                        && uri.getPath() != null && uri.getPath().startsWith("/api/webhooks/");
                return ok ? uri : null;
            }
            return uri;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String normalizePublicUrl(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    public boolean isEnabled() {
        return webhook != null;
    }

    public record Result(String name, int position, Long fastestLapMillis) {}

    public record RotationRound(String track, String vehicleClass, Integer raceLaps, Integer qualifyMinutes, Integer aiDifficulty) {}

    public record HumanStanding(String name, int rank, int points, int wins, int podiums, int races) {}

    public void raceFinished(String track, int rounds, List<Result> results) {
        raceFinished(null, track, rounds, results, List.of());
    }

    public void raceFinished(String raceId, String track, int rounds, List<Result> results, List<LapChartRenderer.DriverSeries> humanLaps) {
        if (!isEnabled() || results.isEmpty()) {
            return;
        }

        List<Result> podium = results.stream().sorted(java.util.Comparator.comparingInt(Result::position)).limit(3).toList();
        StringBuilder text = new StringBuilder();
        String[] medals = {"🥇", "🥈", "🥉"};
        for (int i = 0; i < podium.size(); i++) {
            text.append(medals[i]).append(' ').append(clean(podium.get(i).name())).append('\n');
        }
        results.stream().filter(r -> r.fastestLapMillis() != null && r.fastestLapMillis() > 0)
                .min(java.util.Comparator.comparingLong(Result::fastestLapMillis))
                .ifPresent(r -> text.append("\n⏱ Fastest lap: ").append(clean(r.name())).append(' ').append(lap(r.fastestLapMillis())));

        String raceUrl = (!publicUrl.isEmpty() && raceId != null && !raceId.isBlank())
                ? publicUrl + "/race/" + raceId
                : null;
        if (raceUrl != null) {
            text.append("\n\n").append("[View race in Race Manager](").append(raceUrl).append(')');
        }

        byte[] chartPng = LapChartRenderer.renderPng(humanLaps);
        Map<String, Object> payload = embed("Race finished" + (track == null ? "" : " · " + clean(track)), text.toString().trim(), COLOR_RED);
        @SuppressWarnings("unchecked")
        Map<String, Object> embedObj = ((List<Map<String, Object>>) payload.get("embeds")).get(0);
        if (raceUrl != null) {
            embedObj.put("url", raceUrl);
        }
        if (chartPng != null) {
            embedObj.put("image", Map.of("url", "attachment://lap-chart.png"));
            postMultipart(payload, "lap-chart.png", chartPng);
        } else {
            post(payload);
        }
    }

    public void sessionClosed(String sessionName, String winnerName, Integer winnerPoints, List<HumanStanding> humanStandings) {
        if (!isEnabled()) {
            return;
        }
        String title = (sessionName == null || sessionName.isBlank())
                ? "🏆 Championship Complete"
                : "🏆 Championship Complete · " + clean(sessionName);
        StringBuilder desc = new StringBuilder();
        String champion = (winnerName != null && !winnerName.isBlank())
                ? winnerName
                : (humanStandings != null && !humanStandings.isEmpty() ? humanStandings.get(0).name() : null);
        if (champion != null && !champion.isBlank()) {
            desc.append("🎉 **Congratulations ").append(clean(champion)).append("!**");
            if (winnerPoints != null) {
                desc.append(" — **").append(winnerPoints).append(" pts**");
            }
            desc.append('\n');
        }
        if (humanStandings != null && !humanStandings.isEmpty()) {
            if (!desc.isEmpty()) {
                desc.append('\n');
            }
            desc.append("**Human Drivers Results:**\n");
            String[] medals = {"🥇", "🥈", "🥉"};
            for (HumanStanding h : humanStandings) {
                String badge = h.rank() >= 1 && h.rank() <= 3 ? medals[h.rank() - 1] : "#" + h.rank();
                desc.append(badge).append(" **").append(clean(h.name())).append("** — ")
                        .append(h.points()).append(" pts · ")
                        .append(h.wins()).append(h.wins() == 1 ? " win" : " wins").append(" · ")
                        .append(h.podiums()).append(h.podiums() == 1 ? " podium" : " podiums")
                        .append(" (").append(h.races()).append(h.races() == 1 ? " race)" : " races)")
                        .append('\n');
            }
        }
        if (!publicUrl.isEmpty()) {
            desc.append('\n').append("[View Leaderboard in Race Manager](").append(publicUrl).append(')');
        }
        Map<String, Object> payload = embed(title, desc.toString().trim(), COLOR_GOLD);
        if (!publicUrl.isEmpty()) {
            @SuppressWarnings("unchecked")
            Map<String, Object> embedObj = ((List<Map<String, Object>>) payload.get("embeds")).get(0);
            embedObj.put("url", publicUrl);
        }
        post(payload);
    }

    public void serverState(boolean online) {
        if (!isEnabled()) {
            return;
        }
        post(embed(online ? "Game server is online" : "Game server is offline", "", online ? COLOR_GREEN : COLOR_GREY));
    }

    public void serverBackendOnline() {
        if (!isEnabled()) {
            return;
        }
        post(embed("Game server backend is online", "HTTP API is up; checking Steam Master Server reachability...", COLOR_AMBER));
    }

    public void serverSteamReachable(SteamServerCheck.Listing listing) {
        if (!isEnabled() || listing == null) {
            return;
        }
        StringBuilder desc = new StringBuilder();
        desc.append("Server: ").append(clean(listing.name())).append('\n');
        desc.append("Address: ").append(clean(listing.addr())).append('\n');
        if (!listing.map().isBlank()) {
            desc.append("Track: ").append(clean(listing.map().replace('_', ' '))).append('\n');
        }
        desc.append("Players: ").append(listing.players()).append('/').append(listing.maxPlayers());
        post(embed("Game server is reachable on Steam", desc.toString().trim(), COLOR_GREEN));
    }

    public void serverSteamTimeout() {
        if (!isEnabled()) {
            return;
        }
        post(embed("Game server is not listed on Steam yet", "Backend is up, but Steam Master Server hasn't listed it after 5 minutes.", COLOR_GREY));
    }

    public void rotationActivated(String rotationName, List<RotationRound> rounds, boolean liveApplied) {
        if (!isEnabled()) {
            return;
        }
        String title = (rotationName == null || rotationName.isBlank())
                ? "Rotation activated"
                : "Rotation activated · " + clean(rotationName);
        StringBuilder desc = new StringBuilder();
        if (rounds != null && !rounds.isEmpty()) {
            int limit = Math.min(rounds.size(), 15);
            for (int i = 0; i < limit; i++) {
                RotationRound r = rounds.get(i);
                desc.append(i + 1).append(". ");
                desc.append(r.track() != null && !r.track().isBlank() ? clean(r.track()) : "Unknown track");
                if (r.vehicleClass() != null && !r.vehicleClass().isBlank()) {
                    desc.append(" — ").append(clean(r.vehicleClass()));
                }
                List<String> details = new ArrayList<>();
                if (r.raceLaps() != null && r.raceLaps() > 0) {
                    details.add(r.raceLaps() + "L");
                }
                if (r.qualifyMinutes() != null && r.qualifyMinutes() > 0) {
                    details.add("Q " + r.qualifyMinutes() + "m");
                }
                if (r.aiDifficulty() != null) {
                    details.add("AI " + r.aiDifficulty());
                }
                if (!details.isEmpty()) {
                    desc.append(" (").append(String.join(", ", details)).append(')');
                }
                desc.append('\n');
            }
            if (rounds.size() > limit) {
                desc.append("… and ").append(rounds.size() - limit).append(" more round(s)\n");
            }
            desc.append('\n');
        }
        desc.append(liveApplied ? "Applied live to the running server." : "Restarting/pending restart to apply.");
        post(embed(title, desc.toString().trim(), liveApplied ? COLOR_GREEN : COLOR_AMBER));
    }

    static String lap(long millis) {
        return String.format(Locale.ROOT, "%d:%02d.%03d", millis / 60000, (millis / 1000) % 60, millis % 1000);
    }

    // Driver names are chosen by players: no mentions (handled in the payload), no markdown, bounded length
    static String clean(String value) {
        String v = value == null ? "" : value.replaceAll("\\p{Cntrl}", " ").replaceAll("([\\\\*_~`|>@#:\\[\\]()])", "\\\\$1").trim();
        return v.length() > MAX_NAME ? v.substring(0, MAX_NAME) + "…" : v;
    }

    static Map<String, Object> embed(String title, String description, int color) {
        Map<String, Object> embed = new LinkedHashMap<>();
        embed.put("title", title);
        if (!description.isEmpty()) {
            embed.put("description", description);
        }
        embed.put("color", color);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("username", "Race Manager");
        payload.put("embeds", new ArrayList<>(List.of(embed)));
        // Nothing in the message may ping anyone, whatever a driver is called
        payload.put("allowed_mentions", Map.of("parse", List.of()));
        return payload;
    }

    private void post(Map<String, Object> payload) {
        sender.execute(() -> {
            try {
                client.post().uri(webhook).contentType(MediaType.APPLICATION_JSON)
                        .body(RacemgrUtils.JSON.writeValueAsString(payload)).retrieve().toBodilessEntity();
            } catch (Exception e) {
                // Discord rate limits and outages happen: log now and then, never throw
                long now = System.currentTimeMillis();
                if (now - lastFailureLog > 60_000) {
                    lastFailureLog = now;
                    logger.warn("Could not post to Discord: " + e.getClass().getSimpleName());
                }
            }
        });
    }

    private void postMultipart(Map<String, Object> payload, String filename, byte[] pngBytes) {
        sender.execute(() -> {
            try {
                MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
                HttpHeaders jsonHeaders = new HttpHeaders();
                jsonHeaders.setContentType(MediaType.APPLICATION_JSON);
                body.add("payload_json", new HttpEntity<>(RacemgrUtils.JSON.writeValueAsString(payload), jsonHeaders));

                HttpHeaders fileHeaders = new HttpHeaders();
                fileHeaders.setContentType(MediaType.IMAGE_PNG);
                ByteArrayResource resource = new ByteArrayResource(pngBytes) {
                    @Override
                    public String getFilename() {
                        return filename;
                    }
                };
                body.add("files[0]", new HttpEntity<>(resource, fileHeaders));

                client.post().uri(webhook).contentType(MediaType.MULTIPART_FORM_DATA)
                        .body(body).retrieve().toBodilessEntity();
            } catch (Exception e) {
                long now = System.currentTimeMillis();
                if (now - lastFailureLog > 60_000) {
                    lastFailureLog = now;
                    logger.warn("Could not post to Discord: " + e.getClass().getSimpleName());
                }
            }
        });
    }

    /** Waits for queued messages (used by tests). */
    boolean drain(long seconds) throws InterruptedException {
        var latch = new java.util.concurrent.CountDownLatch(1);
        sender.execute(latch::countDown);
        return latch.await(seconds, TimeUnit.SECONDS);
    }

    private static JdkClientHttpRequestFactory factory() {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(10));
        return factory;
    }
}
