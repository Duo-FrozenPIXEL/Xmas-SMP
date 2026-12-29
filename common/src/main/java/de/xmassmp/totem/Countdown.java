package de.xmassmp.totem;

/**
 * Countdown mit Spannungsbogen: Er zählt immer von {@code from} bis 1, füllt aber genau
 * {@code totalTicks}. Die letzten drei Zahlen stehen deutlich länger als die ersten.
 */
final class Countdown {

    private final int from;
    private final int totalTicks;
    /** Tick, an dem die Zahl {@code from - i} erscheint; der letzte Eintrag ist das Ende. */
    private final int[] starts;

    Countdown(int from, int totalTicks) {
        this.from = Math.max(1, from);
        this.totalTicks = Math.max(1, totalTicks);
        this.starts = new int[this.from + 1];
        double sum = 0;
        for (int n = this.from; n >= 1; n--) {
            sum += weight(n);
        }
        double passed = 0;
        for (int i = 0; i < this.from; i++) {
            starts[i] = (int) Math.round(passed / sum * this.totalTicks);
            passed += weight(this.from - i);
        }
        starts[this.from] = this.totalTicks;
    }

    private static double weight(int number) {
        return switch (number) {
            case 1 -> 3.2;
            case 2 -> 2.4;
            case 3 -> 1.9;
            default -> 1;
        };
    }

    /** Angezeigte Zahl nach {@code elapsed} Ticks; nach dem Ende 0. */
    int number(long elapsed) {
        if (elapsed >= totalTicks) {
            return 0;
        }
        int i = from - 1;
        while (i > 0 && starts[i] > elapsed) {
            i--;
        }
        return from - i;
    }

    /** Ticks, seit denen die aktuelle Zahl steht. */
    int sinceChange(long elapsed) {
        int number = number(elapsed);
        return number == 0 ? 0 : (int) (Math.max(0, elapsed) - starts[from - number]);
    }

    /** Wie weit die aktuelle Zahl schon abgelaufen ist, 0–1. */
    double numberProgress(long elapsed) {
        int number = number(elapsed);
        if (number == 0) {
            return 1;
        }
        int i = from - number;
        return Math.min(1, (double) sinceChange(elapsed) / Math.max(1, starts[i + 1] - starts[i]));
    }

    double progress(long elapsed) {
        return Math.max(0, Math.min(1, (double) elapsed / totalTicks));
    }
}
