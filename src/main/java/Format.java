/**
 * Format class
 * Turns numbers into the text shown on screen.
 * @author Ethan Kazenske
 * @version 1.0
 * @since 2026-12-15
 */

public final class Format {

    private Format() {
        // Prevent instantiation
    }

    /**
     * @return a time span such as "4d 21:09:36", or "never" for infinity
     */
    public static String duration(double totalSeconds) {
        if (Double.isInfinite(totalSeconds) || Double.isNaN(totalSeconds)) {
            return "never";
        }
        long seconds = Math.max(0, (long) totalSeconds);
        long days = seconds / 86400;
        long hours = (seconds % 86400) / 3600;
        long minutes = (seconds % 3600) / 60;
        long secs = seconds % 60;
        return String.format("%dd %02d:%02d:%02d", days, hours, minutes, secs);
    }
}
