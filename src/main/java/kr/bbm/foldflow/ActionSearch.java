package kr.bbm.foldflow;

import java.util.Locale;

final class ActionSearch {
    static String key(String label) {
        return label.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]","")
                .replace("와이파이","wifi").replace("유에스비","usb").replace("adb","디버깅")
                .replace("베터리","배터리").replace("battery","배터리").replace("심","sim")
                .replace("볼륨","음량").replace("핸드폰","휴대전화");
    }

    static boolean matches(String query, String label) {
        String term = key(query);
        if (term.isEmpty()) return false;
        String haystack = key(label);
        if (haystack.contains(term)) return true;
        for (var token : query.trim().split("\\s+")) {
            String word = key(token);
            if (!word.isEmpty() && !haystack.contains(word)) return false;
        }
        return true;
    }

    static String keywords(Workflow.Source source) {
        return source.label + " " + source.name() + " " + switch (source) {
            case BATTERY -> "배터리 퍼센트 잔량";
            case POWER_SAVE, CHARGING -> "배터리";
            case USAGE_GB -> "데이터 사용량 회선 SIM 모바일 데이터";
            case HOUR, MINUTE, DAY -> "날짜 시간 현재 시간";
            case NEW_MONTH -> "일 주 월 연 날짜 변경 초기화 새 달 달이 바뀌었는지 확인";
            case DARK -> "다크모드 테마";
            case CALL_MINUTES -> "전화 발신 통화 사용량 회선 분 SIM";
            case SMS_COUNT -> "문자 발신 SMS 건수 사용량 회선 SIM";
            case DATA_SIM -> "데이터 회선 기본 유심";
            case MAIN_SIM, SHARE_SIM, SMS_SIM, VOICE_SIM -> "회선 유심";
            case GPS -> "위치 서비스";
            case MUSIC, ALARM_VOLUME, RING_VOLUME -> "소리 음량";
            default -> "";
        };
    }
}
