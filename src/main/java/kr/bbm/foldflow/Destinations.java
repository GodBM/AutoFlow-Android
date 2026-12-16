package kr.bbm.foldflow;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.provider.Settings;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Resolve public, user-facing intents only. Stored shortcuts never contain arbitrary intent URIs. */
final class Destinations {
    record Target(String key, String title, String action, String uri) {
        Intent intent() {
            Intent intent = new Intent(action);
            if (uri != null) intent.setData(Uri.parse(uri));
            return intent;
        }
    }
    record App(String pkg, String label, List<Target> actions) {}
    static final List<Target> PAGES = List.of(
            new Target("connections", "연결", Settings.ACTION_WIRELESS_SETTINGS, null),
            new Target("wifi", "Wi-Fi", Settings.ACTION_WIFI_SETTINGS, null),
            new Target("bluetooth", "블루투스", Settings.ACTION_BLUETOOTH_SETTINGS, null),
            new Target("usage", "데이터 사용량", "android.settings.DATA_USAGE_SETTINGS", null),
            new Target("network", "모바일 네트워크", Settings.ACTION_DATA_ROAMING_SETTINGS, null),
            new Target("display", "디스플레이", Settings.ACTION_DISPLAY_SETTINGS, null),
            new Target("battery", "절전 모드", Settings.ACTION_BATTERY_SAVER_SETTINGS, null),
            new Target("sound", "소리 및 진동", Settings.ACTION_SOUND_SETTINGS, null),
            new Target("notifications", "알림", "android.settings.NOTIFICATION_SETTINGS", null),
            new Target("applications", "애플리케이션", Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS, null),
            new Target("ip", "Wi-Fi 고급 설정", "android.settings.WIFI_IP_SETTINGS", null),
            new Target("airplane", "비행기 모드", "android.settings.AIRPLANE_MODE_SETTINGS", null),
            new Target("vpn", "VPN", "android.settings.VPN_SETTINGS", null),
            new Target("nfc", "NFC", "android.settings.NFC_SETTINGS", null),
            new Target("pay", "비접촉 결제", "android.settings.NFC_PAYMENT_SETTINGS", null),
            new Target("cast", "화면 공유", "android.settings.CAST_SETTINGS", null),
            new Target("operator", "네트워크 사업자", "android.settings.NETWORK_OPERATOR_SETTINGS", null),
            new Target("apn", "액세스 포인트 이름", "android.settings.APN_SETTINGS", null),
            new Target("profiles", "SIM 프로필", "android.settings.MANAGE_ALL_SIM_PROFILES_SETTINGS", null),
            new Target("print", "인쇄", "android.settings.ACTION_PRINT_SETTINGS", null),
            new Target("hotspot", "모바일 핫스팟 및 테더링", "android.settings.TETHER_SETTINGS", null),
            new Target("dns", "프라이빗 DNS", "android.settings.PRIVATE_DNS_SETTINGS", null),
            new Target("sharing", "연결 공유", "android.settings.CONNECTION_SHARING_SETTINGS", null),
            new Target("paired", "연결된 기기", "android.settings.CONNECTED_DEVICE_SETTINGS", null),
            new Target("usb", "USB 연결", "android.settings.USB_SETTINGS", null),
            new Target("rotate", "자동 회전", "android.settings.AUTO_ROTATE_SETTINGS", null),
            new Target("night", "편안하게 화면 보기", "android.settings.NIGHT_DISPLAY_SETTINGS", null),
            new Target("saver", "화면 보호기", "android.settings.DREAM_SETTINGS", null),
            new Target("wallpaper", "배경화면", "android.settings.WALLPAPER_SETTINGS", null),
            new Target("dark", "다크 모드", "android.settings.DARK_THEME_SETTINGS", null),
            new Target("brightness", "밝기", "android.settings.BRIGHTNESS_SETTINGS", null),
            new Target("appAlerts", "앱별 알림", "android.settings.ALL_APPS_NOTIFICATION_SETTINGS", null),
            new Target("dnd", "방해 금지", "android.settings.ZEN_MODE_SETTINGS", null),
            new Target("priority", "방해 금지 예외", "android.settings.ZEN_MODE_PRIORITY_SETTINGS", null),
            new Target("policy", "방해 금지 권한", "android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS", null),
            new Target("history", "알림 기록", "android.settings.NOTIFICATION_HISTORY", null),
            new Target("bubbles", "알림 버블", "android.settings.NOTIFICATION_BUBBLE_SETTINGS", null),
            new Target("assistant", "알림 도우미", "android.settings.NOTIFICATION_ASSISTANT_SETTINGS", null),
            new Target("powerApps", "배터리 사용 최적화", "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS", null),
            new Target("storage", "저장공간", "android.settings.INTERNAL_STORAGE_SETTINGS", null),
            new Target("external", "외장 메모리", "android.settings.MEMORY_CARD_SETTINGS", null),
            new Target("power", "배터리 사용량", "android.intent.action.POWER_USAGE_SUMMARY", null),
            new Target("all", "모든 앱", "android.settings.MANAGE_ALL_APPLICATIONS_SETTINGS", null),
            new Target("defaults", "기본 앱", "android.settings.MANAGE_DEFAULT_APPS_SETTINGS", null),
            new Target("launcher", "홈 앱", "android.settings.HOME_SETTINGS", null),
            new Target("webview", "WebView 구현", "android.settings.WEBVIEW_SETTINGS", null),
            new Target("overlay", "다른 앱 위에 표시", "android.settings.action.MANAGE_OVERLAY_PERMISSION", null),
            new Target("write", "시스템 설정 변경 권한", "android.settings.action.MANAGE_WRITE_SETTINGS", null),
            new Target("access", "사용정보 접근", "android.settings.USAGE_ACCESS_SETTINGS", null),
            new Target("alerts", "알림 접근", "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS", null),
            new Target("files", "모든 파일 접근", "android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION", null),
            new Target("privacy", "개인정보 보호", "android.settings.PRIVACY_SETTINGS", null),
            new Target("security", "보안", "android.settings.SECURITY_SETTINGS", null),
            new Target("location", "위치", "android.settings.LOCATION_SOURCE_SETTINGS", null),
            new Target("account", "계정 및 동기화", "android.settings.SYNC_SETTINGS", null),
            new Target("wallet", "빠른 액세스 지갑", "android.settings.QUICK_ACCESS_WALLET_SETTINGS", null),
            new Target("work", "업무 정책", "android.settings.SHOW_WORK_POLICY_INFO", null),
            new Target("accessibility", "접근성", "android.settings.ACCESSIBILITY_SETTINGS", null),
            new Target("captions", "자막 설정", "android.settings.CAPTIONING_SETTINGS", null),
            new Target("voice", "음성 입력", "android.settings.VOICE_INPUT_SETTINGS", null),
            new Target("tts", "텍스트 읽어주기", "com.android.settings.TTS_SETTINGS", null),
            new Target("settings", "설정 홈", "android.settings.SETTINGS", null),
            new Target("clock", "날짜 및 시간", "android.settings.DATE_SETTINGS", null),
            new Target("language", "언어", "android.settings.LOCALE_SETTINGS", null),
            new Target("region", "지역 환경설정", "android.settings.REGIONAL_PREFERENCES_SETTINGS", null),
            new Target("keyboard", "키보드 목록", "android.settings.INPUT_METHOD_SETTINGS", null),
            new Target("physical", "하드웨어 키보드", "android.settings.HARD_KEYBOARD_SETTINGS", null),
            new Target("dict", "사용자 사전", "android.settings.USER_DICTIONARY_SETTINGS", null),
            new Target("info", "휴대전화 정보", "android.settings.DEVICE_INFO_SETTINGS", null),
            new Target("regulatory", "규제 정보", "android.settings.SHOW_REGULATORY_INFO", null),
            new Target("updates", "소프트웨어 업데이트", "android.settings.SYSTEM_UPDATE_SETTINGS", null),
            new Target("about", "Android 버전", "android.settings.FIRMWARE_VERSION", null),
            new Target("developer", "개발자 옵션", "android.settings.APPLICATION_DEVELOPMENT_SETTINGS", null));
    record Category(String label, String keys) {
        String[] pages() { return keys.split(" "); }
    }
    static final List<Category> CATEGORIES = List.of(
            new Category("연결", "connections wifi bluetooth network usage ip airplane vpn nfc pay cast operator apn profiles print hotspot dns sharing paired usb"),
            new Category("디스플레이", "display rotate night saver wallpaper dark brightness"),
            new Category("소리 및 알림", "sound notifications appAlerts dnd priority policy history bubbles assistant"),
            new Category("배터리 및 저장공간", "battery powerApps storage external power"),
            new Category("앱 및 기본 앱", "applications all defaults launcher webview overlay write access alerts files"),
            new Category("개인정보 및 보안", "privacy security location account wallet work"),
            new Category("접근성", "accessibility captions voice tts"),
            new Category("일반 관리", "settings clock language region keyboard physical dict info regulatory updates about"),
            new Category("개발자 옵션", "developer"));
    static final List<Target> ACTIONS = List.of(
            new Target("alarms", "알람 목록", "android.intent.action.SHOW_ALARMS", null),
            new Target("timers", "타이머", "android.intent.action.SHOW_TIMERS", null),
            new Target("camera", "사진 모드", "android.media.action.STILL_IMAGE_CAMERA", null),
            new Target("video", "동영상 모드", "android.media.action.VIDEO_CAMERA", null),
            new Target("calendar", "캘린더 일정", Intent.ACTION_VIEW, "content://com.android.calendar/time/"),
            new Target("dial", "키패드", Intent.ACTION_DIAL, "tel:"),
            new Target("compose", "새 이메일", Intent.ACTION_SENDTO, "mailto:"),
            new Target("message", "새 메시지", Intent.ACTION_SENDTO, "smsto:"),
            new Target("contacts", "연락처 목록", Intent.ACTION_VIEW, "content://com.android.contacts/contacts"));
    private final PackageManager pm;
    Destinations(Context context) { pm = context.getPackageManager(); }

    private static boolean publicActivity(ResolveInfo info) {
        return info != null && info.activityInfo != null && info.activityInfo.exported
                && info.activityInfo.enabled && info.activityInfo.permission == null;
    }

    List<App> apps() {
        Map<String, App> result = new LinkedHashMap<>();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (var info : pm.queryIntentActivities(launcher, 0)) {
            if (!publicActivity(info)) continue;
            String pkg = info.activityInfo.packageName;
            result.putIfAbsent(pkg, new App(pkg, info.loadLabel(pm).toString(), new ArrayList<>()));
        }
        for (Target action : ACTIONS) {
            for (var info : pm.queryIntentActivities(action.intent(), PackageManager.MATCH_DEFAULT_ONLY)) {
                if (!publicActivity(info)) continue;
                App app = result.get(info.activityInfo.packageName);
                if (app != null && !app.actions().contains(action)) app.actions().add(action);
            }
        }
        var sorted = new ArrayList<>(result.values());
        sorted.sort(java.util.Comparator.comparing(App::label, java.text.Collator.getInstance()));
        return sorted;
    }

    String label(String pkg) {
        try { return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(); }
        catch (PackageManager.NameNotFoundException unavailable) { return pkg; }
    }

    Intent preferences(Workflow.Step step, boolean single) {
        var opt = DeviceOption.of(step);
        if (single && opt != null && opt.detailAction() != null) {
            var direct = new Intent(opt.detailAction()).setPackage("com.android.settings");
            if (publicActivity(pm.resolveActivity(direct,PackageManager.MATCH_DEFAULT_ONLY))) return direct;
        }
        if (opt != null) {
            try { return resolve(new Workflow.Step(Workflow.Kind.OPEN, opt.label, opt.page, "", false)); }
            catch (RuntimeException unavailable) { return new Intent(Settings.ACTION_SETTINGS); }
        }
        if (!step.third().isEmpty() && !"notify".equals(step.second())) return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", step.third(), null));
        return resolve(step);
    }

    String describe(Workflow.Step step) {
        var option = DeviceOption.of(step);
        if (option != null) return option.label + " · " + DeviceOption.mode(step);
        String prefix = step.third().isEmpty() ? "설정" : label(step.third());
        String detail = switch (step.second()) {
            case "launch" -> "앱 실행";
            case "notify" -> "알림 설정";
            case "details" -> "앱 정보";
            default -> java.util.stream.Stream.concat(PAGES.stream(), ACTIONS.stream())
                    .filter(t -> t.key().equals(step.second())).map(Target::title).findFirst().orElse("앱 링크");
        };
        return prefix + " › " + detail;
    }

    Intent resolve(Workflow.Step step) {
        if (step.kind() == Workflow.Kind.ACTION) {
            if (DeviceOption.of(step) != null) throw new IllegalArgumentException("설정 변경은 화면이 아닙니다.");
            step = step.second().startsWith("link:")
                    ? new Workflow.Step(Workflow.Kind.OPEN, step.second().substring(5), "link", step.third(), false)
                    : new Workflow.Step(Workflow.Kind.OPEN, step.first(), step.second(), step.third(), false);
        }
        if (step.kind() != Workflow.Kind.OPEN) throw new IllegalArgumentException();
        String key = step.second(), pkg = step.third();
        Intent intent;
        if (pkg.isEmpty()) {
            intent = PAGES.stream().filter(t -> t.key().equals(key)).findFirst().orElseThrow().intent();
            // Only system activities can receive device settings intents.
            var receiver = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
            if (!publicActivity(receiver) || (receiver.activityInfo.applicationInfo.flags
                    & android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0)
                throw new IllegalStateException("이 기기에서 지원하지 않는 화면입니다.");
            intent.setPackage(receiver.activityInfo.packageName);
        } else if (key.equals("link")) {
            Uri uri = Uri.parse(step.first());
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getHost().isBlank()
                    || uri.getUserInfo() != null || step.first().length() > 2048)
                throw new IllegalArgumentException("HTTPS 주소를 확인하세요.");
            intent = new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(pkg);
        } else if (key.equals("launch")) {
            intent = pm.getLaunchIntentForPackage(pkg);
        } else if (key.equals("details") || key.equals("notify")) {
            if (pm.getLaunchIntentForPackage(pkg) == null) throw new IllegalStateException("설치된 앱을 확인하세요.");
            intent = key.equals("details")
                    ? new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
                    : new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg);
        } else {
            intent = ACTIONS.stream().filter(t -> t.key().equals(key)).findFirst().orElseThrow().intent().setPackage(pkg);
            if (key.equals("calendar")) intent.setData(Uri.parse("content://com.android.calendar/time/" + System.currentTimeMillis()));
        }
        if (intent == null || !publicActivity(pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)))
            throw new IllegalStateException("현재 이 화면을 열 수 없습니다. 앱과 지원 동작을 확인하세요.");
        return intent;
    }
}
