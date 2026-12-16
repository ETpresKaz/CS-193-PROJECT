/**
 * Suggestion record
 * One line in a search bar's autofill list: the name to fill in and a short
 * description of what it is.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */

public record Suggestion(String name, String description) {

    public Suggestion {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("Name cannot be null or empty");
        }
        if (description == null) {
            throw new IllegalArgumentException("Description cannot be null");
        }
    }

    /**
     * Keeps the suggestions whose name matches the query, ignoring case: names
     * that start with it first, then names that contain it, each in list order.
     * An empty query keeps everything.
     */
    public static java.util.List<Suggestion> filter(java.util.List<Suggestion> all, String query) {
        String q = query == null ? "" : query.trim().toLowerCase();
        java.util.List<Suggestion> starts = new java.util.ArrayList<>();
        java.util.List<Suggestion> contains = new java.util.ArrayList<>();
        for (Suggestion suggestion : all) {
            String name = suggestion.name().toLowerCase();
            if (name.startsWith(q)) {
                starts.add(suggestion);
            } else if (name.contains(q)) {
                contains.add(suggestion);
            }
        }
        starts.addAll(contains);
        return starts;
    }

    /**
     * How the suggestion shows in the list.
     */
    @Override
    public String toString() {
        return name + "  -  " + description;
    }
}
