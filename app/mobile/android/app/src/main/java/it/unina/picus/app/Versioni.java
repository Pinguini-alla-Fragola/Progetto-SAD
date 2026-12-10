package it.unina.picus.app;

/** Confronta versioni del tipo 1.2.3; le parti mancanti o non numeriche valgono 0. */
final class Versioni {

    private Versioni() {
    }

    static boolean piuRecente(String candidata, String installata) {
        int[] a = parti(candidata);
        int[] b = parti(installata);
        for (int i = 0; i < 3; i++) {
            if (a[i] != b[i]) {
                return a[i] > b[i];
            }
        }
        return false;
    }

    private static int[] parti(String versione) {
        int[] numeri = new int[3];
        if (versione == null) {
            return numeri;
        }
        String[] pezzi = versione.trim().split("[.-]");
        for (int i = 0; i < 3 && i < pezzi.length; i++) {
            try {
                numeri[i] = Integer.parseInt(pezzi[i]);
            } catch (NumberFormatException e) {
                numeri[i] = 0;
            }
        }
        return numeri;
    }
}
