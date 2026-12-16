package kr.bbm.foldflow;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/** Runs with the caller's own uid. No shell interpreter or caller-supplied commands. */
final class NetworkUsage {
    private static Process start(String timeout, String option) throws IOException {
        return new ProcessBuilder("/system/bin/dumpsys", "-t", timeout, "netstats", option)
                .redirectErrorStream(true).start();
    }

    private static BufferedReader reader(Process p) {
        return new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
    }

    static SimPolicy.Usage read(int main, int share, long start) throws Exception {
        if (main <= 0 || share <= 0 || main == share) throw new IOException("두 회선의 SIM ID를 확인하세요.");
        checkCycle(start);
        Process poll = start("8", "--poll");
        try (var output = reader(poll)) {
            boolean polled = false;
            for (String line; (line = output.readLine()) != null;) polled |= line.contains("Forced poll");
            if (poll.waitFor() != 0 || !polled) throw new IOException("기기에서 SIM 사용량 갱신을 허용하지 않았어요.");
        } finally {
            poll.destroy();
        }
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        Process dump = start("10", "--full");
        try (var output = reader(dump)) {
            var totals = UsageHistory.read(output, main, share, start);
            while (output.readLine() != null) { /* Drain without retaining any app or network details. */ }
            if (dump.waitFor() != 0) throw new IOException("SIM 사용량 조회에 실패했어요.");
            checkCycle(start);
            return totals;
        } finally {
            dump.destroy();
        }
    }
    private static void checkCycle(long cycle) throws IOException {
        long now = Instant.now().getEpochSecond();
        if (cycle > now || now - cycle > 32L * 86400)
            throw new IOException("데이터 사용량 조회 기간이 잘못됐어요.");
    }
}
