package com.repcheck.api.service;

import com.repcheck.api.dto.AdminDtos.ServerLoadResponse;
import com.sun.management.OperatingSystemMXBean;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Measures the server from the inside, for hosts whose free plan hides its CPU graph. */
@Service
public class ServerLoadService {

    private static final Path CGROUP = Path.of("/sys/fs/cgroup");
    private static final int DATABASE_TRIPS = 3;

    private final JdbcTemplate jdbc;
    private final OperatingSystemMXBean system =
            (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();

    public ServerLoadService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ServerLoadResponse now() {
        // The quickest of a few trips: how far away the database is when nothing is in the way.
        double database = Double.MAX_VALUE;
        for (int i = 0; i < DATABASE_TRIPS; i++) {
            long from = System.nanoTime();
            jdbc.queryForObject("SELECT 1", Integer.class);
            database = Math.min(database, (System.nanoTime() - from) / 1e6);
        }
        return new ServerLoadResponse(System.nanoTime() / 1_000_000, system.getProcessCpuTime() / 1_000_000,
                cpuLimit(lines("cpu.max")), throttledMs(lines("cpu.stat")), Math.round(database * 10) / 10.0);
    }

    /** "10000 100000" means 10 ms in every 100 ms: a tenth of a core. "max 100000" means no limit. */
    static Double cpuLimit(List<String> cpuMax) {
        String[] parts = cpuMax.isEmpty() ? new String[0] : cpuMax.get(0).trim().split("\\s+");
        if (parts.length < 2 || "max".equals(parts[0])) {
            return null;
        }
        return Double.parseDouble(parts[0]) / Double.parseDouble(parts[1]);
    }

    /** Time the host made this server wait because it had used up its share of CPU. */
    static Long throttledMs(List<String> cpuStat) {
        return cpuStat.stream().filter(l -> l.startsWith("throttled_usec "))
                .map(l -> Long.parseLong(l.substring(l.indexOf(' ') + 1).trim()) / 1000).findFirst().orElse(null);
    }

    private static List<String> lines(String file) {
        try {
            return Files.readAllLines(CGROUP.resolve(file));
        } catch (IOException | SecurityException e) {
            return List.of();
        }
    }
}
