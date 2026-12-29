package de.autol;

/** Schadensformeln aus Minecraft, ohne Minecraft-Klassen (dadurch einzeln testbar). */
final class Physik {
    private Physik() {}

    /** Fallschaden in Lebenspunkten; sicher = Bloecke ohne Schaden (normal 3).
     *  Die 0.02 gleichen Rundungen der Flugbahn aus, lieber etwas zu viel als zu wenig. */
    static double fallSchaden(double hoehe, double sicher, double faktor) {
        return Math.max(0, Math.floor((hoehe + 0.02 - sicher) * faktor));
    }

    /** Elytra-Aufprall an einer Wand: es zaehlt nur das verlorene waagerechte Tempo. */
    static double wandSchaden(double vorher, double nachher) {
        return Math.max(0, (vorher - nachher) * 10 - 3);
    }

    /** Explosion ohne Deckung; staerke: Creeper 3, TNT 4, Bett/Anker 5, Kristall 6. */
    static double explosion(double abstand, double staerke) {
        double wirkung = 1 - abstand / (staerke * 2);
        if (wirkung <= 0) return 0;
        return (wirkung * wirkung + wirkung) / 2 * 7 * staerke * 2 + 1;
    }

    /** stufe: 0 friedlich, 1 einfach, 2 normal, 3 schwer. */
    static double schwierigkeit(double schaden, int stufe) {
        return switch (stufe) {
            case 0 -> 0;
            case 1 -> Math.min(schaden / 2 + 1, schaden);
            case 3 -> schaden * 1.5;
            default -> schaden;
        };
    }

    static double ruestung(double schaden, double ruestung, double haerte) {
        double wert = Math.clamp(ruestung - schaden / (2 + haerte / 4), ruestung * 0.2, 20.0);
        return schaden * (1 - wert / 25);
    }

    /** Anteil des Schadens, der nach Schutz-Verzauberungen und Resistenz uebrig bleibt. */
    static double schutzFaktor(int schutzpunkte, int resistenz) {
        return Math.max(0, 1 - resistenz * 0.2) * (1 - Math.clamp(schutzpunkte, 0, 20) / 25.0);
    }
}
