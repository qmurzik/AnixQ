package ru.qmods.anixq.findprobe;
import java.net.URI;
import java.util.Locale;

final class ProbeRules {
    private ProbeRules() {}
    static URI httpsUri(String raw) {
        try {
            URI u = URI.create(raw.trim());
            if (!"https".equalsIgnoreCase(u.getScheme()) || u.getHost() == null ||
                u.getRawUserInfo() != null || (u.getPort() != -1 && u.getPort() != 443)) return null;
            return u;
        } catch (RuntimeException ex) { return null; }
    }
    static boolean findAnimePage(String raw) {
        URI u = httpsUri(raw);
        if (u == null) return false;
        String h = u.getHost().toLowerCase(Locale.ROOT);
        return (h.equals("findanime.me") || h.endsWith(".findanime.me")) &&
            u.getRawQuery() == null && u.getRawFragment() == null;
    }
    static String mediaMime(String raw, int selection) {
        URI u = httpsUri(raw);
        if (u == null) return null;
        if (selection == 1) return "application/x-mpegURL";
        if (selection == 2) return "application/dash+xml";
        if (selection == 3) return "video/mp4";
        String path = u.getPath().toLowerCase(Locale.ROOT);
        if (path.endsWith(".m3u8")) return "application/x-mpegURL";
        if (path.endsWith(".mpd")) return "application/dash+xml";
        if (path.endsWith(".mp4")) return "video/mp4";
        return null;
    }
    static String status(int code) {
        if (code >= 200 && code < 300) return "ответ получен (не подтверждает видео)";
        if (code >= 300 && code < 400) return "перенаправление (не выполнено)";
        if (code == 404) return "страница не найдена";
        if (code == 401 || code == 403) return "доступ ограничен";
        if (code == 429) return "лимит запросов";
        return "ответ сервера";
    }
}
