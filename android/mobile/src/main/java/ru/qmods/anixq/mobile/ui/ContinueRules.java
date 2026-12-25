package ru.qmods.anixq.mobile.ui;

import java.math.BigDecimal;
import java.util.List;


/** Catalog-order selection, independent of the network, Android, and wall-clock time. */
final class ContinueRules {
    private ContinueRules() {}
    interface Id<T> { int read(T e); }
    interface Number<T> { String read(T e); }
    interface Watched<T> { boolean test(T e); }
    private static boolean finite(double v) { return !Double.isNaN(v) && !Double.isInfinite(v); }

    // Keep the mobile player's existing end-of-episode threshold (strictly greater).
    static boolean finished(double pos, double dur) {
        return finite(pos) && finite(dur) && dur > 0 && pos / dur > .92;
    }

    static boolean sameNumber(String a, String b) {
        if (a == null || b == null || a.trim().isEmpty() || b.trim().isEmpty()) return false;
        if (a.equals(b)) return true;
        try { return new BigDecimal(a).compareTo(new BigDecimal(b)) == 0; }
        catch (NumberFormatException ignored) { return false; }
    }

    // Called only for one exact title or an independently verified catalog alias. Never use
    // position in a list as identity, and never resolve an ambiguous cross-source episode.
    static <T> int index(List<T> list, Id<T> id, Number<T> number,
                         int savedId, String savedNumber, boolean sameCatalog) {
        int unique = -1;
        for (int i = 0; i < list.size(); i++) {
            T e = list.get(i);
            boolean numberMatches = sameNumber(number.read(e), savedNumber);
            if (sameCatalog && id.read(e) == savedId &&
                    (numberMatches || savedNumber == null || savedNumber.trim().isEmpty())) return i;
            if (numberMatches) unique = unique == -1 ? i : -2;
        }
        return unique < 0 ? -1 : unique;
    }

    static <T> int following(List<T> list, int current, Number<T> number, Watched<T> watched) {
        if (current < 0 || current >= list.size()) return -1;
        String old = number.read(list.get(current));
        for (int i = current + 1; i < list.size(); i++) {
            T e = list.get(i);
            if (!sameNumber(number.read(e), old) && !watched.test(e)) return i;
        }
        return -1;
    }

    static String remaining(double pos, double dur) {
        if (!finite(pos) || !finite(dur) || pos < 0 || dur <= 0) return null;
        int minutes = (int) Math.ceil(Math.max(0, dur - pos) / 60);
        if (minutes == 0) return null;
        return "осталось " + (minutes >= 60 ? minutes / 60 + " ч " + minutes % 60 + " мин" : minutes + " мин");
    }
}
