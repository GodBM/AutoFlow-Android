package kr.bbm.foldflow;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class UsageHistory {
    private static final Pattern IDENTITY = Pattern.compile("\\{((?:[^{}]|\\{[^{}]*\\})*)\\}");
    private static final Pattern SUB_ID = Pattern.compile("\\bsubId=(\\d+)");
    private static final Pattern DURATION = Pattern.compile("NetworkStatsHistory: bucketDuration=(\\d+)");
    private static final Pattern BUCKET = Pattern.compile("st=(\\d+) rb=(\\d+) rp=\\d+ tb=(\\d+)(?:\\s.*)?");
    private static final Pattern MOBILE = Pattern.compile("(?:^|, )type=0(?:,|$)");

    static SimPolicy.Usage read(BufferedReader reader, int main, int share, long start) throws IOException {
        boolean inXt = false;
        long[] total = {0, 0};
        Set<Integer> seen = new HashSet<>();
        int index = -1;
        long duration = 0;
        for (String line; (line = reader.readLine()) != null;) {
            if (!line.isEmpty() && !Character.isWhitespace(line.charAt(0))) {
                if (inXt) break;
                inXt = line.equals("Xt stats:");
                continue;
            }
            if (!inXt) continue;
            if (line.contains("ident=")) {
                index = identityIndex(line, main, share);
                duration = 0;
            } else if (index >= 0) {
                String value = line.trim();
                if (value.startsWith("NetworkStatsHistory:")) {
                    Matcher matcher = DURATION.matcher(value);
                    if (!matcher.matches()) throw new IOException("사용량 시간 구간을 읽을 수 없습니다.");
                    duration = Long.parseLong(matcher.group(1));
                    if (duration <= 0 || start % duration != 0)
                        throw new IOException("기기 통계 구간과 초기화 시각이 맞지 않아 조회를 보류했어요. 정각으로 설정한 후 확인하세요.");
                } else if (value.startsWith("st=")) {
                    Matcher matcher = BUCKET.matcher(value);
                    if (!matcher.matches() || duration <= 0)
                        throw new IOException("Android 사용량 형식을 해석할 수 없습니다.");
                    seen.add(index);
                    if (Long.parseLong(matcher.group(1)) >= start) {
                        total[index] = Math.addExact(total[index], Math.addExact(
                                Long.parseLong(matcher.group(2)), Long.parseLong(matcher.group(3))));
                    }
                }
            }
        }
        if (seen.size() != 2) throw new IOException("두 SIM의 독립 사용량 기록을 확인할 수 없습니다.");
        return new SimPolicy.Usage(total[0], total[1]);
    }

    private static int identityIndex(String line, int main, int share) throws IOException {
        Matcher identities = IDENTITY.matcher(line);
        Set<Integer> found = new HashSet<>();
        int count = 0;
        int metered = 0;
        while (identities.find()) {
            count++;
            String entry = identities.group(1);
            if (!MOBILE.matcher(entry).find() || !entry.contains(", metered=true,")) continue;
            Matcher id = SUB_ID.matcher(entry);
            if (!id.find()) throw new IOException("SIM ID가 없는 모바일 사용량 기록입니다.");
            found.add(Integer.parseInt(id.group(1)));
            metered++;
        }
        if (!found.contains(main) && !found.contains(share)) return -1;
        if (found.size() != 1 || count != metered)
            throw new IOException("SIM별 사용량을 독립적으로 집계할 수 없습니다.");
        return found.contains(main) ? 0 : 1;
    }
}
