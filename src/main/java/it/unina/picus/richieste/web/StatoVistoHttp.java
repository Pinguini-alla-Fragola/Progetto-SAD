package it.unina.picus.richieste.web;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

/**
 * Legge l'intestazione {@code If-Match} dei comandi sulla pratica: il browser vi scrive lo stato che mostrava, ad
 * esempio {@code "IN_PROGRAMMAZIONE"}. Senza intestazione, o con il solo {@code *}, il comando vale sulla pratica
 * com'è. {@code If-Match} usa il confronto forte su valori opachi (RFC 9110, §8.8.3 e §13.1.1): i tag deboli
 * ({@code W/"…"}) e i tag forti che non sono uno stato della richiesta non corrispondono mai, e il comando vale solo se
 * la pratica è in uno degli stati indicati dai tag forti. Le virgole separano i tag solo fuori dalle virgolette; un
 * valore malformato, compreso un {@code *} dentro un elenco, non corrisponde a nessuno stato.
 */
final class StatoVistoHttp {
    static final String INTESTAZIONE = "If-Match";
    private static final String DEBOLE = "W/";
    private static final String VIRGOLETTE = "\"";
    private static final String JOLLY = "*";

    private StatoVistoHttp() {}

    /**
     * Stati in cui il client ammette il comando.
     *
     * @param valore valore dell'intestazione: {@code *} oppure un elenco di entity-tag separati da virgola
     * @return stati indicati dai tag forti riconosciuti, vuoto se nessun tag può corrispondere; {@code null} se il
     *         client non pone precondizioni
     */
    static Set<StatoRichiesta> di(String valore) {
        if (valore == null || valore.isBlank()) {
            return null;
        }
        String intestazione = valore.strip();
        if (intestazione.equals(JOLLY)) {
            return null;
        }
        Set<StatoRichiesta> forti = EnumSet.noneOf(StatoRichiesta.class);
        int i = prossimoTag(intestazione, 0);
        while (i < intestazione.length()) {
            Optional<Tag> tag = leggiTag(intestazione, i);
            if (tag.isEmpty()) {
                return Set.of();
            }
            if (!tag.get().debole()) {
                aggiungiSeStato(forti, tag.get().opaco());
            }
            i = prossimoTag(intestazione, tag.get().fine());
        }
        return Set.copyOf(forti);
    }

    /**
     * Un entity-tag dell'elenco.
     *
     * @param opaco valore senza virgolette
     * @param debole se il tag inizia con {@code W/}
     * @param fine posizione dopo il tag
     */
    private record Tag(String opaco, boolean debole, int fine) {}

    /** Salta spazi e virgole tra un tag e l'altro. */
    private static int prossimoTag(String intestazione, int da) {
        int i = da;
        while (i < intestazione.length()
                && (intestazione.charAt(i) == ',' || Character.isWhitespace(intestazione.charAt(i)))) {
            i++;
        }
        return i;
    }

    /** {@return il tag che inizia nella posizione indicata, vuoto se rende malformata l'intestazione} */
    private static Optional<Tag> leggiTag(String intestazione, int da) {
        boolean debole = intestazione.startsWith(DEBOLE, da);
        int inizio = debole ? da + DEBOLE.length() : da;
        Tag tag;
        if (intestazione.startsWith(VIRGOLETTE, inizio)) {
            int chiusura = intestazione.indexOf(VIRGOLETTE, inizio + 1);
            if (chiusura < 0) {
                return Optional.empty();
            }
            tag = new Tag(intestazione.substring(inizio + 1, chiusura), debole, chiusura + 1);
        } else {
            // Forma senza virgolette, tollerata per i client che scrivono lo stato nudo.
            int fine = fineSenzaVirgolette(intestazione, inizio);
            tag = new Tag(intestazione.substring(inizio, fine), debole, fine);
            if (tag.opaco().equals(JOLLY)) {
                // Il jolly vale solo come intestazione intera: dentro un elenco la rende malformata.
                return Optional.empty();
            }
        }
        return separatoreOFine(intestazione, tag.fine()) ? Optional.of(tag) : Optional.empty();
    }

    /** Dopo un tag possono seguire solo spazi e poi una virgola o la fine dell'intestazione. */
    private static boolean separatoreOFine(String intestazione, int da) {
        int i = da;
        while (i < intestazione.length() && Character.isWhitespace(intestazione.charAt(i))) {
            i++;
        }
        return i == intestazione.length() || intestazione.charAt(i) == ',';
    }

    private static int fineSenzaVirgolette(String intestazione, int inizio) {
        int fine = inizio;
        while (fine < intestazione.length() && intestazione.charAt(fine) != ','
                && !Character.isWhitespace(intestazione.charAt(fine))) {
            fine++;
        }
        return fine;
    }

    private static void aggiungiSeStato(Set<StatoRichiesta> stati, String opaco) {
        for (StatoRichiesta stato : StatoRichiesta.values()) {
            if (stato.name().equals(opaco)) {
                stati.add(stato);
                return;
            }
        }
    }
}
