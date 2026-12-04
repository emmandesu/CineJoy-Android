package pk.cinejoy.app;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class DownloadRanges {
    private static final Pattern RANGE = Pattern.compile("bytes ([0-9]+)-([0-9]+)/([0-9]+)");

    static String strongTag(String tag) {
        return tag != null && tag.length() >= 2 && tag.length() <= 512 && tag.startsWith("\"")
                && tag.endsWith("\"") ? tag : "";
    }

    static long resumeTotal(long offset, long expected, String tag, int code, String range,
                            String responseTag, long bodyLength) {
        if (offset <= 0 || strongTag(tag).isEmpty() || code != 206 || range == null
                || responseTag != null && !tag.equals(responseTag)) return -1;
        Matcher match = RANGE.matcher(range);
        if (!match.matches()) return -1;
        try {
            long start = Long.parseLong(match.group(1));
            long end = Long.parseLong(match.group(2));
            long total = Long.parseLong(match.group(3));
            if (start != offset || end < start || end != total - 1
                    || expected >= 0 && total != expected
                    || bodyLength >= 0 && bodyLength != end - start + 1) return -1;
            return total;
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }

    private DownloadRanges() { }
}
