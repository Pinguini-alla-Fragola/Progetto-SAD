package it.unina.picus.comunicazioni.interno.applicazione;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.TipoDestinatari;
import it.unina.picus.comunicazioni.interno.dominio.AllegatoRicevuto;
import it.unina.picus.comunicazioni.interno.dominio.BozzaComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.LetturaGruppo;
import it.unina.picus.comunicazioni.interno.dominio.RegolaDestinatari;

/** Ripulisce i campi ricevuti, così che le regole lavorino sempre su dati nella stessa forma. */
final class NormalizzatoreComunicazione {

    private NormalizzatoreComunicazione() {
    }

    static BozzaComunicazione normalizza(ComandoInvioComunicazione comando) {
        if (comando == null) {
            return new BozzaComunicazione(null, null, null, Set.of(), LetturaGruppo.LEGGIBILE, List.of(),
                    GenereComunicazione.COMUNICAZIONE);
        }
        Set<UUID> gruppo = new HashSet<>();
        LetturaGruppo lettura = leggiGruppo(comando.gruppo(), gruppo);
        return new BozzaComunicazione(testo(comando.titolo()), contenuto(comando.contenuto()),
                tipo(comando.destinatariTipo()), gruppo, lettura, allegati(comando.allegati()), genere(comando.genere()));
    }

    /**
     * Ripulisce il testo della comunicazione, per l'invio e per l'anteprima allo stesso modo: toglie le righe vuote
     * iniziali e gli spazi finali, ma lascia il rientro della prima riga, che in Markdown conta (quattro spazi fanno un
     * blocco di codice). Un testo vuoto diventa {@code null}.
     */
    static String contenuto(String valore) {
        if (valore == null || valore.isBlank()) {
            return null;
        }
        String ripulito = valore.stripTrailing();
        return ripulito.substring(inizioPrimaRigaPiena(ripulito));
    }

    /**
     * Dove comincia la prima riga che contiene qualcosa oltre agli spazi. Avanza un carattere alla volta: un a capo
     * ({@code \n}, {@code \r} o {@code \r\n}) sposta l'inizio alla riga dopo, uno spazio non lo sposta, il primo
     * carattere visibile ferma la ricerca. Così il rientro della prima riga piena resta com'è.
     */
    private static int inizioPrimaRigaPiena(String testo) {
        int inizioRiga = 0;
        for (int i = 0; i < testo.length(); i++) {
            char carattere = testo.charAt(i);
            if (carattere == '\n' || carattere == '\r') {
                inizioRiga = i + 1;
            } else if (!Character.isWhitespace(carattere)) {
                return inizioRiga;
            }
        }
        return inizioRiga;
    }

    /** Toglie gli spazi ai bordi, lasciando com'è il testo interno; un testo vuoto diventa {@code null}. */
    static String testo(String valore) {
        if (valore == null) {
            return null;
        }
        String ripulito = valore.strip();
        return ripulito.isEmpty() ? null : ripulito;
    }

    /**
     * Converte il nome del genere. Un genere assente vale come comunicazione, così i client che non lo indicano
     * continuano a inviare comunicazioni.
     *
     * @return il genere, oppure {@code null} se il nome non esiste
     */
    static GenereComunicazione genere(String valore) {
        String nome = testo(valore);
        if (nome == null) {
            return GenereComunicazione.COMUNICAZIONE;
        }
        try {
            return GenereComunicazione.valueOf(nome);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Converte il nome del tipo di destinatari.
     *
     * @return il tipo, oppure {@code null} se manca o non esiste
     */
    static TipoDestinatari tipo(String valore) {
        String nome = testo(valore);
        if (nome == null) {
            return null;
        }
        try {
            return TipoDestinatari.valueOf(nome);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Converte gli identificativi del gruppo. Gli elementi ricevuti si contano prima di convertirli e di togliere
     * le ripetizioni: oltre il limite non se ne converte nessuno.
     */
    private static LetturaGruppo leggiGruppo(List<String> valori, Set<UUID> gruppo) {
        if (valori == null) {
            return LetturaGruppo.LEGGIBILE;
        }
        if (valori.size() > RegolaDestinatari.MASSIMO_GRUPPO) {
            return LetturaGruppo.TROPPO_GRANDE;
        }
        for (String valore : valori) {
            try {
                gruppo.add(UUID.fromString(valore.strip()));
            } catch (IllegalArgumentException | NullPointerException e) {
                return LetturaGruppo.ILLEGGIBILE;
            }
        }
        return LetturaGruppo.LEGGIBILE;
    }

    /** Tiene del nome del file solo l'ultima parte: un nome come {@code ../../segreto.txt} diventa {@code segreto.txt}. */
    private static List<AllegatoRicevuto> allegati(List<AllegatoRicevuto> allegati) {
        if (allegati == null) {
            return List.of();
        }
        return allegati.stream().filter(Objects::nonNull)
                .map(allegato -> allegato.conNomeFile(nomeFile(allegato.nomeFile())))
                .toList();
    }

    private static String nomeFile(String nome) {
        if (nome == null) {
            return null;
        }
        int separatore = Math.max(nome.lastIndexOf('/'), nome.lastIndexOf('\\'));
        return testo(nome.substring(separatore + 1));
    }
}
