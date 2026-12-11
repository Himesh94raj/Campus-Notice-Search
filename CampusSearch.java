import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Dependency-free local notice search. Run with Java 21+. */
public class CampusSearch {
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");
    private static final Comparator<Result> BEST_FIRST =
        Comparator.comparingDouble(Result::score).reversed().thenComparing(r -> r.notice().id());
    record Notice(String id, String title, String body) {}
    record Result(Notice notice, double score) {}

    static List<String> tokenize(String input) {
        return WORD.matcher(Normalizer.normalize(input, Normalizer.Form.NFKC)
            .toLowerCase(Locale.ROOT)).results().map(m -> m.group()).toList();
    }

    static List<Notice> load(Path path) throws IOException {
        var notices = new ArrayList<Notice>();
        var ids = new HashSet<String>();
        int number = 0;
        for (String line : Files.readAllLines(path)) {
            number++;
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] fields = line.split("\\t", -1);
            if (fields.length != 3 || Arrays.stream(fields).anyMatch(String::isBlank))
                throw new IllegalArgumentException("Expected ID, title and body on line " + number);
            if (!ids.add(fields[0])) throw new IllegalArgumentException("Duplicate ID: " + fields[0]);
            notices.add(new Notice(fields[0], fields[1], fields[2]));
        }
        if (notices.isEmpty()) throw new IllegalArgumentException("No notices in " + path);
        return List.copyOf(notices);
    }

    static final class Index {
        private final List<Notice> notices;
        private final Map<String, Map<Integer, Integer>> postings = new HashMap<>();
        private final List<Set<String>> titles = new ArrayList<>();
        private final int[] lengths;
        private final double average;

        Index(List<Notice> notices) {
            this.notices = List.copyOf(notices);
            lengths = new int[notices.size()];
            for (int id = 0; id < notices.size(); id++) {
                var n = notices.get(id);
                titles.add(Set.copyOf(tokenize(n.title())));
                var words = tokenize(n.title() + " " + n.body());
                lengths[id] = words.size();
                for (String word : words)
                    postings.computeIfAbsent(word, key -> new HashMap<>()).merge(id, 1, Integer::sum);
            }
            average = Math.max(1, Arrays.stream(lengths).average().orElse(0));
        }

        List<Result> search(String query, int limit) {
            if (limit < 1) throw new IllegalArgumentException("Limit must be positive");
            var scores = new HashMap<Integer, Double>();
            for (String term : new LinkedHashSet<>(tokenize(query))) {
                var matches = postings.get(term);
                if (matches == null) continue;
                double idf = Math.log1p((notices.size() - matches.size() + .5) / (matches.size() + .5));
                matches.forEach((id, tf) -> {
                    double normalizer = 1.2 * (.25 + .75 * lengths[id] / average);
                    double score = idf * (tf * 2.2 / (tf + normalizer));
                    if (titles.get(id).contains(term)) score *= 1.35;
                    scores.merge(id, score, Double::sum);
                });
            }
            return scores.entrySet().stream()
                .map(e -> new Result(notices.get(e.getKey()), e.getValue()))
                .sorted(BEST_FIRST).limit(limit).toList();
        }
    }

    static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }

    static void test(Index index, Path queries) throws IOException {
        int topOne = 0, count = 0;
        double reciprocalSum = 0;
        for (String line : Files.readAllLines(queries)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            var fields = line.split("\\t", -1);
            check(fields.length == 2 && !fields[0].isBlank() && !fields[1].isBlank(), "Query fixture format");
            count++;
            var matches = index.search(fields[0], 5);
            int rank = 0;
            for (int i = 0; i < matches.size(); i++) {
                if (matches.get(i).notice().id().equals(fields[1])) { rank = i + 1; break; }
            }
            if (rank == 1) topOne++;
            if (rank > 0) reciprocalSum += 1.0 / rank;
        }
        check(count >= 10 && topOne >= count - 2, "Ranked search regression");
        check(index.search("   ", 5).isEmpty(), "Blank query");
        check(index.search("unfindableplaceholder987", 5).isEmpty(), "Unknown term");
        check(index.search("SCHOLARSHIP!", 2).equals(index.search("scholarship", 2)), "Case and punctuation");
        check(index.search("campus", 1).size() == 1, "Limit");
        var tied = new Index(List.of(new Notice("b", "Same", "Body"), new Notice("a", "Same", "Body")));
        check(tied.search("same", 2).get(0).notice().id().equals("a"), "Stable tie order");
        System.out.printf(Locale.ROOT, "Passed: %d labeled queries, %d top-1, MRR@5 %.3f, 5 behavior checks.%n",
            count, topOne, reciprocalSum / count);
    }

    public static void main(String... args) {
        if (args.length == 0) {
            System.out.println("Usage: java CampusSearch.java \"search terms\" [notices.tsv] | --self-test");
            return;
        }
        try {
            var index = new Index(load(Path.of(args.length == 2 ? args[1] : "data/notices.tsv")));
            if (args[0].equals("--self-test")) { test(index, Path.of("data/queries.tsv")); return; }
            var results = index.search(args[0], 5);
            if (results.isEmpty()) System.out.println("No matching notices.");
            int rank = 1;
            for (var r : results)
                System.out.printf(Locale.ROOT, "%d. %s [%s] (%.2f)%n   %s%n", rank++,
                    r.notice().title(), r.notice().id(), r.score(), r.notice().body());
        } catch (IOException | IllegalArgumentException ex) {
            System.err.println("Search could not run: " + ex.getMessage());
            System.exit(2);
        }
    }
}
