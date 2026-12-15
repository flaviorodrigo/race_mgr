package com.coop.racemgr.notify;

import com.coop.racemgr.model.Race;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class DiscordNotifierTest {
    private HttpServer server;
    private final List<String> bodies = new CopyOnWriteArrayList<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/webhooks/1/token", exchange -> {
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private DiscordNotifier notifier() {
        return new DiscordNotifier("http://127.0.0.1:" + server.getAddress().getPort() + "/api/webhooks/1/token", false);
    }

    @Test
    void isOffWithoutAWebhookOrWithAnAddressThatIsNotDiscords() {
        assertThat(new DiscordNotifier("", true).isEnabled()).isFalse();
        assertThat(new DiscordNotifier("https://evil.example/api/webhooks/1/x", true).isEnabled()).isFalse();
        assertThat(new DiscordNotifier("http://discord.com/api/webhooks/1/x", true).isEnabled()).isFalse();
        assertThat(new DiscordNotifier("https://discord.com/other/path", true).isEnabled()).isFalse();
        assertThat(new DiscordNotifier("https://discord.com.evil.example/api/webhooks/1/x", true).isEnabled()).isFalse();
        assertThat(new DiscordNotifier("https://discord.com/api/webhooks/123/abc", true).isEnabled()).isTrue();
        assertThat(new DiscordNotifier("https://discordapp.com/api/webhooks/123/abc", true).isEnabled()).isTrue();
    }

    @Test
    void postsARaceResultThatCannotPingAnyone() throws Exception {
        var notifier = notifier();
        notifier.raceFinished("Spa-Francorchamps", 0, List.of(
                new DiscordNotifier.Result("@everyone **Ayrton**", 1, 117285L),
                new DiscordNotifier.Result("Alain", 2, 117000L),
                new DiscordNotifier.Result("Nigel", 3, null),
                new DiscordNotifier.Result("Mika", 4, null)));
        assertThat(notifier.drain(5)).isTrue();

        assertThat(bodies).hasSize(1);
        JsonNode body = JsonMapper.shared().readTree(bodies.get(0));
        assertThat(body.path("allowed_mentions").path("parse").isArray()).isTrue();
        assertThat(body.path("allowed_mentions").path("parse").size()).isZero();
        String text = body.path("embeds").get(0).path("description").asString();
        assertThat(text).contains("🥇").contains("🥈").contains("🥉").doesNotContain("Mika");
        // Markdown and mentions in a driver name are neutralised
        assertThat(text).contains("\\@everyone \\*\\*Ayrton\\*\\*");
        assertThat(text).contains("Fastest lap: Alain 1:57.000");
        assertThat(body.path("embeds").get(0).path("title").asString()).contains("Spa-Francorchamps");
    }

    @Test
    void postsServerStateChanges() throws Exception {
        var notifier = notifier();
        notifier.serverState(false);
        notifier.serverState(true);
        assertThat(notifier.drain(5)).isTrue();

        assertThat(bodies).hasSize(2);
        assertThat(bodies.get(0)).contains("offline");
        assertThat(bodies.get(1)).contains("online");
    }

    @Test
    void anUnreachableWebhookNeverThrows() throws Exception {
        server.stop(0);
        var notifier = notifier();
        notifier.serverState(true);
        assertThat(notifier.drain(10)).isTrue();
    }

    @Test
    void formatsLapTimesAndNames() {
        assertThat(DiscordNotifier.lap(117285)).isEqualTo("1:57.285");
        assertThat(DiscordNotifier.lap(59001)).isEqualTo("0:59.001");
        assertThat(DiscordNotifier.clean("x".repeat(50))).hasSize(33);
        assertThat(DiscordNotifier.clean("a\nb")).isEqualTo("a b");
    }

    @Test
    void onlyAnnouncesRecentFinishedRaces() {
        long now = 1_800_000_000L;
        Map<String, Object> race1 = Map.of("results", List.of(
                Map.of("name", "A", "attributes", Map.of("RacePosition", 1, "FastestLapTime", 90000)),
                Map.of("name", "B", "attributes", Map.of("RacePosition", 2, "FastestLapTime", 91000))));

        var race = new Race();
        race.setFinished(true);
        race.setEnd_time(String.valueOf(now - 60));
        race.setStages(Map.of("race1", race1));
        race.setSetup(Map.of("TrackId", 42));

        var prepared = RaceAnnouncement.prepare(race, now).orElseThrow();
        assertThat(prepared.trackId()).isEqualTo("42");
        assertThat(prepared.results()).extracting(DiscordNotifier.Result::name).containsExactly("A", "B");

        // Old (history imported after a restart), unfinished, or without a race stage: stay quiet
        race.setEnd_time(String.valueOf(now - 3 * 3600));
        assertThat(RaceAnnouncement.prepare(race, now)).isEmpty();
        race.setEnd_time(String.valueOf(now - 60));
        race.setFinished(false);
        assertThat(RaceAnnouncement.prepare(race, now)).isEmpty();
        race.setFinished(true);
        race.setStages(Map.of("qualifying1", race1));
        assertThat(RaceAnnouncement.prepare(race, now)).isEmpty();
    }

    @Test
    void skipsAnnouncementWhenAllHumanPlayersDnf() {
        long now = 1_800_000_000L;
        var race = new Race();
        race.setFinished(true);
        race.setEnd_time(String.valueOf(now - 60));
        race.setSetup(Map.of("TrackId", 42));
        race.setStages(Map.of("race1", Map.of("results", List.of(
                Map.of("name", "Bot 1", "is_player", false, "attributes", Map.of("RacePosition", 1, "State", "Finished")),
                Map.of("name", "McRod", "is_player", true, "attributes", Map.of("RacePosition", 2, "State", "Retired"))
        ))));
        assertThat(RaceAnnouncement.prepare(race, now)).isEmpty();

        race.setStages(Map.of("race1", Map.of("results", List.of(
                Map.of("name", "Bot 1", "is_player", false, "attributes", Map.of("RacePosition", 1, "State", "Finished")),
                Map.of("name", "McRod", "is_player", true, "attributes", Map.of("RacePosition", 2, "State", "Finished")),
                Map.of("name", "mbr_gt", "is_player", true, "attributes", Map.of("RacePosition", 3, "State", "Retired"))
        ))));
        assertThat(RaceAnnouncement.prepare(race, now)).isPresent();
    }

    @Test
    void postsBackendAndSteamReachabilityMessages() throws Exception {
        var notifier = notifier();
        notifier.serverBackendOnline();
        notifier.serverSteamReachable(new SteamServerCheck.Listing("McRod AMS2 Server", "71.178.26.6:27016", "Brasilia_Full", 0, 22, "joinable"));
        notifier.serverSteamTimeout();
        assertThat(notifier.drain(5)).isTrue();

        assertThat(bodies).hasSize(3);
        assertThat(bodies.get(0)).contains("Game server backend is online").contains("checking Steam");
        assertThat(bodies.get(1)).contains("Game server is reachable on Steam").contains("McRod AMS2 Server").contains("Brasilia Full");
        assertThat(bodies.get(2)).contains("Game server is not listed on Steam yet");
    }

    @Test
    void postsRotationActivatedMessage() throws Exception {
        var notifier = notifier();
        notifier.rotationActivated("F1 1991 Season", List.of(
                new DiscordNotifier.RotationRound("Interlagos", "Formula Classic Gen 4", 10, 10, 92),
                new DiscordNotifier.RotationRound("Suzuka GP", "Formula Classic Gen 4", 12, 10, 92)
        ), true);
        assertThat(notifier.drain(5)).isTrue();

        assertThat(bodies).hasSize(1);
        assertThat(bodies.get(0))
                .contains("Rotation activated · F1 1991 Season")
                .contains("1. Interlagos — Formula Classic Gen 4 (10L, Q 10m, AI 92)")
                .contains("2. Suzuka GP — Formula Classic Gen 4 (12L, Q 10m, AI 92)")
                .contains("Applied live to the running server.");
    }

    @Test
    void postsRaceFinishedWithHumanLapChartAndLink() throws Exception {
        var notifier = new DiscordNotifier("http://127.0.0.1:" + server.getAddress().getPort() + "/api/webhooks/1/token", "https://race.example.com/", false);
        var humanLaps = List.of(new LapChartRenderer.DriverSeries("McRod", List.of(
                new LapChartRenderer.LapPoint(1, 95_123, 2),
                new LapChartRenderer.LapPoint(2, 94_456, 1)
        )));
        notifier.raceFinished("race-123", "Interlagos", 1, List.of(
                new DiscordNotifier.Result("McRod", 1, 94_456L)
        ), humanLaps);
        assertThat(notifier.drain(5)).isTrue();

        assertThat(bodies).hasSize(1);
        assertThat(bodies.get(0))
                .contains("Race finished · Interlagos")
                .contains("https://race.example.com/race/race-123")
                .contains("attachment://lap-chart.png")
                .contains("lap-chart.png");
    }

    @Test
    void extractsHumanLapsOnlyForDiscordChart() {
        long now = 1_800_000_000L;
        var race = new Race();
        race.setRace_id("race-456");
        race.setFinished(true);
        race.setEnd_time(String.valueOf(now - 60));
        race.setSetup(Map.of("TrackId", 42));
        race.setStages(Map.of("race1", Map.of(
                "results", List.of(
                        Map.of("name", "Ayrton Senna", "is_player", false, "attributes", Map.of("RacePosition", 1, "State", "Finished")),
                        Map.of("name", "McRod", "is_player", true, "attributes", Map.of("RacePosition", 2, "State", "Finished"))
                ),
                "drivers", List.of(
                        Map.of("name", "Ayrton Senna", "laps", List.of(Map.of("lap", 1, "time", 90000, "valid", true, "position", 1))),
                        Map.of("name", "McRod", "laps", List.of(Map.of("lap", 1, "time", 91000, "valid", true, "position", 2)))
                )
        )));
        var prepared = RaceAnnouncement.prepare(race, now).orElseThrow();
        assertThat(prepared.raceId()).isEqualTo("race-456");
        assertThat(prepared.humanLaps()).hasSize(1);
        assertThat(prepared.humanLaps().get(0).name()).isEqualTo("McRod");
        assertThat(prepared.humanLaps().get(0).points()).hasSize(1);
        assertThat(prepared.humanLaps().get(0).points().get(0).position()).isEqualTo(2);
    }

    @Test
    void postsCelebrationWhenSessionClosesWithHumanStandings() throws Exception {
        var notifier = new DiscordNotifier(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/api/webhooks/1/token",
                "https://race.example.com/",
                false);
        notifier.sessionClosed("Marcelo Celebration", "McRod", 75, List.of(
                new DiscordNotifier.HumanStanding("McRod", 1, 75, 3, 3, 3),
                new DiscordNotifier.HumanStanding("Marcelo", 4, 36, 0, 1, 3)));
        assertThat(notifier.drain(5)).isTrue();

        assertThat(bodies).hasSize(1);
        JsonNode body = JsonMapper.shared().readTree(bodies.get(0));
        String title = body.path("embeds").get(0).path("title").asString();
        String desc = body.path("embeds").get(0).path("description").asString();
        assertThat(title).contains("Championship Complete").contains("Marcelo Celebration");
        assertThat(desc).contains("Congratulations McRod!").contains("75 pts")
                .contains("🥇 **McRod** — 75 pts · 3 wins · 3 podiums (3 races)")
                .contains("#4 **Marcelo** — 36 pts · 0 wins · 1 podium (3 races)")
                .contains("https://race.example.com");
    }
}
