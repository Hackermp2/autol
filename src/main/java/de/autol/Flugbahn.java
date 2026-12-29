package de.autol;

/** Berechnet Tick fuer Tick voraus, wo der Spieler landet oder gegenfliegt. */
final class Flugbahn {
    enum Art { FREI, WEICH, LAVA, BODEN, WAND }

    /** ticks: Zeit bis zum Aufprall, hoehe: gesamte Fallhoehe, wand: Wandschaden ohne Schutz. */
    record Ergebnis(Art art, int ticks, double hoehe, double wand, double x, double y, double z) {}

    static final int NICHTS = 0, WEICH = 1, LAVA = 2;

    interface Welt {
        boolean blockiert(double x0, double y0, double z0, double x1, double y1, double z1);
        int stoff(double x0, double y0, double z0, double x1, double y1, double z1);
    }

    private static final double RAND = 1e-3;   // Beruehren zaehlt nicht als Zusammenstoss
    private static final double SCHRITT = 0.4;

    private final Welt welt;
    private final double breite, groesse;      // halbe Breite, Hoehe der Hitbox
    private double x, y, z, vx, vy, vz, fall;

    Flugbahn(Welt welt, double breite, double groesse, double x, double y, double z,
             double vx, double vy, double vz, double fall) {
        this.welt = welt; this.breite = breite; this.groesse = groesse;
        this.x = x; this.y = y; this.z = z;
        this.vx = vx; this.vy = vy; this.vz = vz;
        this.fall = fall;
    }

    /** Normaler Fall. lenkt: Lauftaste gedrueckt, das waagerechte Tempo bleibt dann etwa gleich. */
    Ergebnis fallen(double schwerkraft, boolean lenkt, int maxTicks) {
        if (fest(x, y, z)) return ergebnis(Art.FREI, 0, 0);
        for (int t = 1; t <= maxTicks; t++) {
            Ergebnis e = bewegen(t, Double.MAX_VALUE);
            if (e != null) return e;
            vy = (vy - schwerkraft) * 0.98;
            if (!lenkt) { vx *= 0.91; vz *= 0.91; }
        }
        return ergebnis(Art.FREI, maxTicks, 0);
    }

    /** Elytra-Flug mit gleichbleibender Blickrichtung. minWand: ab diesem Wandschaden wird gemeldet. */
    Ergebnis gleiten(double schwerkraft, float neigung, float drehung, boolean rakete, double minWand, int maxTicks) {
        if (fest(x, y, z)) return ergebnis(Art.FREI, 0, 0);
        for (int t = 1; t <= maxTicks; t++) {
            if (vy > -0.5 && fall > 1) fall = 1; // wie im Spiel: flacher Flug baut keine Fallhoehe auf
            gleitTempo(schwerkraft, Math.toRadians(neigung), Math.toRadians(drehung), rakete);
            Ergebnis e = bewegen(t, minWand);
            if (e != null) return e;
        }
        return ergebnis(Art.FREI, maxTicks, 0);
    }

    private void gleitTempo(double g, double neigung, double drehung, boolean rakete) {
        double cos = Math.cos(neigung), sin = Math.sin(neigung);
        double lx = -Math.sin(drehung) * cos, ly = -sin, lz = Math.cos(drehung) * cos;
        if (rakete) {
            vx += lx * 0.1 + (lx * 1.5 - vx) * 0.5;
            vy += ly * 0.1 + (ly * 1.5 - vy) * 0.5;
            vz += lz * 0.1 + (lz * 1.5 - vz) * 0.5;
        }
        double blick = Math.hypot(lx, lz), tempo = Math.hypot(vx, vz), auftrieb = cos * cos;
        vy += g * (-1 + auftrieb * 0.75);
        if (blick > 1e-6) {
            if (vy < 0) {
                double i = vy * -0.1 * auftrieb;
                vx += lx * i / blick; vy += i; vz += lz * i / blick;
            }
            if (neigung < 0) {
                double i = tempo * -sin * 0.04;
                vx -= lx * i / blick; vy += i * 3.2; vz -= lz * i / blick;
            }
            vx += (lx / blick * tempo - vx) * 0.1;
            vz += (lz / blick * tempo - vz) * 0.1;
        }
        vx *= 0.99; vy *= 0.98; vz *= 0.99;
    }

    /** Ein Tick Bewegung; liefert etwas, sobald die Bahn endet. */
    private Ergebnis bewegen(int t, double minWand) {
        // Schneller Weg: ist die ganze Strecke leer, muss nicht in kleinen Schritten geprueft werden
        double x0 = Math.min(x, x + vx) - breite, x1 = Math.max(x, x + vx) + breite;
        double y0 = Math.min(y, y + vy), y1 = Math.max(y, y + vy) + groesse;
        double z0 = Math.min(z, z + vz) - breite, z1 = Math.max(z, z + vz) + breite;
        if (!welt.blockiert(x0, y0, z0, x1, y1, z1) && welt.stoff(x0, y0, z0, x1, y1, z1) == NICHTS) {
            x += vx; y += vy; z += vz;
            fall = Math.max(0, fall - Math.min(vy, 0));
            return null;
        }
        int n = Math.max(1, (int) Math.ceil(Math.max(Math.abs(vy), Math.max(Math.abs(vx), Math.abs(vz))) / SCHRITT));
        for (int i = 0; i < n; i++) {
            double dy = vy / n;
            if (dy != 0) {
                if (!fest(x, y + dy, z)) {
                    y += dy;
                    if (dy < 0) fall -= dy;
                } else if (dy < 0) {
                    double frei = 0, zu = dy; // genaue Bodenhoehe eingrenzen
                    for (int k = 0; k < 8; k++) {
                        double mitte = (frei + zu) / 2;
                        if (fest(x, y + mitte, z)) zu = mitte; else frei = mitte;
                    }
                    y += frei; fall -= frei;
                    return ergebnis(Art.BODEN, t, 0);
                } else {
                    vy = 0; // Decke
                }
            }
            double vorher = Math.hypot(vx, vz);
            boolean gegen = false;
            if (vx != 0) { if (fest(x + vx / n, y, z)) { vx = 0; gegen = true; } else x += vx / n; }
            if (vz != 0) { if (fest(x, y, z + vz / n)) { vz = 0; gegen = true; } else z += vz / n; }
            if (gegen) {
                double schaden = Physik.wandSchaden(vorher, Math.hypot(vx, vz));
                if (schaden > 0 && schaden >= minWand) return ergebnis(Art.WAND, t, schaden);
            }
            int stoff = welt.stoff(x - breite, y, z - breite, x + breite, y + groesse, z + breite);
            if (stoff == WEICH) return ergebnis(Art.WEICH, t, 0);
            if (stoff == LAVA) return ergebnis(Art.LAVA, t, 0);
        }
        return null;
    }

    private boolean fest(double x, double y, double z) {
        return welt.blockiert(x - breite + RAND, y + RAND, z - breite + RAND,
                x + breite - RAND, y + groesse - RAND, z + breite - RAND);
    }

    private Ergebnis ergebnis(Art art, int ticks, double wand) {
        return new Ergebnis(art, ticks, fall, wand, x, y, z);
    }
}
