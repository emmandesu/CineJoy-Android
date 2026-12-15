package pk.cinejoy.app;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Organize saved files without renaming, moving or merging the underlying downloads. */
final class DownloadShelf {
    enum Sort {
        RECENT("Recently added"), NAME("Title A–Z"), SIZE("Largest first"), DURATION("Longest first");
        final String label;
        Sort(String label) { this.label = label; }
        static Sort read(String value) {
            for (Sort sort : values()) if (sort.name().equals(value)) return sort;
            return RECENT;
        }
    }

    private static final Pattern EPISODE = Pattern.compile(
            "(?i)(?<![\\p{L}\\d])(?:s(?:eason)?[ ._-]*(\\d{1,3})[ ._-]*e(?:p(?:isode)?)?[ ._-]*(\\d{1,4})"
            + "|(\\d{1,2})x(\\d{1,3}))(?!\\d)");
    private static String clean(String value) {
        return value.replaceAll("[._\\s]+", " ").replaceAll("[\\s\\-–—(\\[]+$", "").trim();
    }

    static String code(String value) {
        if (value == null) return "";
        Matcher match = EPISODE.matcher(value);
        return match.find() ? number(match) : "";
    }

    private static String number(Matcher match) {
        int first = match.group(1) != null ? 1 : 3;
        return String.format(Locale.ROOT, "S%02dE%02d", Integer.parseInt(match.group(first)),
                Integer.parseInt(match.group(first + 1)));
    }

    static final class Part {
        final DownloadLibrary.Entry file;
        String series = "", key = "", code = "";
        int season, episode;
        Part(DownloadLibrary.Entry entry) {
            file = entry;
            String catalog = entry.movie == null ? "" : entry.movie.catalogPath();
            if (!entry.playable() || catalog.startsWith("/movie/")) return;
            String metadata = entry.movie == null ? null : entry.movie.title + " " + entry.movie.episodeCode();
            for (String value : new String[]{entry.title, entry.filename, metadata}) {
                if (value == null) continue;
                Matcher match = EPISODE.matcher(value);
                if (!match.find()) continue;
                String name = clean(value.substring(0, match.start()));
                if (catalog.startsWith("/tv/") && code(entry.movie.title).isEmpty()) name = entry.movie.title;
                if (name.isEmpty()) continue;
                series = name;
                key = catalog.isEmpty() ? "name/" + name.toLowerCase(Locale.ROOT) : catalog;
                code = number(match);
                int first = match.group(1) != null ? 1 : 3;
                season = Integer.parseInt(match.group(first));
                episode = Integer.parseInt(match.group(first + 1));
                return;
            }
        }
        boolean matches(String[] words) {
            String text = (file.title + " " + file.filename + " " + series + " " + code + " "
                    + (file.movie == null ? "" : file.movie.title)
                    + (code.isEmpty() ? "" : " Season " + season + " Episode " + episode + " S" + season + "E" + episode))
                    .toLowerCase(Locale.ROOT);
            for (String word : words) if (!text.contains(word)) return false;
            return true;
        }
        String title() {
            return code.isEmpty() || !code(file.title).isEmpty() ? file.title : file.title + " · " + code;
        }
    }

    static final class Group {
        final List<Part> parts = new ArrayList<>();
        long bytes, added, duration;
        int seasons;
        void add(Part part) {
            parts.add(part);
            bytes += Math.max(0, part.file.size);
            added = Math.max(added, part.file.added);
            duration += Math.max(0, part.file.durationMs);
        }
        void organize() {
            parts.sort(Comparator.comparingInt((Part p) -> p.season).thenComparingInt(p -> p.episode));
            int last = -1;
            for (Part part : parts) if (part.season != last) {
                seasons++;
                last = part.season;
            }
        }
        boolean series() { return parts.size() > 1; }
        String title() { return series() ? parts.get(0).series : parts.get(0).title(); }
        String summary() {
            return seasons + (seasons == 1 ? " season" : " seasons") + " · " + parts.size() + " episodes";
        }
        DownloadLibrary.Entry representative() {
            for (Part part : parts) if (part.file.movie != null) return part.file;
            return parts.get(0).file;
        }
    }

    static List<Group> build(List<DownloadLibrary.Entry> files, String query, Sort order) {
        Map<String,Group> groups = new LinkedHashMap<>();
        String[] words = query.trim().toLowerCase(Locale.ROOT).split("\\s+");
        for (DownloadLibrary.Entry file : files) {
            Part part = new Part(file);
            if (!part.matches(words)) continue;
            String key = part.key.isEmpty() ? "single/" + groups.size() : part.key;
            groups.computeIfAbsent(key, ignored -> new Group()).add(part);
        }
        List<Group> result = new ArrayList<>(groups.values());
        for (Group group : result) group.organize();
        Comparator<Group> name = Comparator.comparing(Group::title, String.CASE_INSENSITIVE_ORDER);
        Comparator<Group> comparator;
        switch (order) {
            case SIZE: comparator = Comparator.comparingLong((Group g) -> g.bytes).reversed(); break;
            case DURATION: comparator = Comparator.comparingLong((Group g) -> g.duration).reversed(); break;
            case NAME: comparator = name; break;
            default: comparator = Comparator.comparingLong((Group g) -> g.added).reversed();
        }
        result.sort(comparator.thenComparing(name));
        return result;
    }
}
