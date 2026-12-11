package it.unina.picus.stato.interno.dominio;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import it.unina.picus.stato.api.OperazioneNonConsentitaException;
import it.unina.picus.stato.api.StatoPubblico;
import it.unina.picus.stato.api.StatoPubblico.Aggiornamento;
import it.unina.picus.stato.api.StatoPubblico.StatoManutenzione;

/**
 * Una manutenzione programmata. Lo stato non si scrive: dipende dall'ora e dalla finestra, quindi cambia da solo
 * quando la finestra inizia e finisce. Ogni modifica restituisce una nuova manutenzione. Una manutenzione conclusa
 * non si modifica più e resta nello storico così com'è.
 *
 * @param id            identificativo stabile usato nei dati pubblici
 * @param titolo        descrizione sintetica
 * @param motivo        perché serve l'intervento
 * @param componenti    identificativi dei servizi interessati
 * @param inizio        inizio della finestra
 * @param fine          fine della finestra
 * @param aggiornamenti messaggi pubblicati, dal più vecchio al più recente
 */
public record Manutenzione(String id, String titolo, String motivo, List<String> componenti, Instant inizio,
                           Instant fine, List<Aggiornamento> aggiornamenti) implements ConId {
    static final Duration TOLLERANZA_INIZIO = Duration.ofMinutes(5);
    static final Duration DURATA_MASSIMA = Duration.ofDays(7);
    static final int LUNGHEZZA_MOTIVO = 500;

    public Manutenzione {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("La manutenzione non ha un identificativo");
        titolo = Validazione.riga(titolo, "Il titolo", Validazione.LUNGHEZZA_TITOLO);
        motivo = Validazione.riga(motivo, "Il motivo", LUNGHEZZA_MOTIVO);
        componenti = Validazione.servizi(componenti);
        if (inizio == null || fine == null) throw new IllegalArgumentException("Inizio e fine sono obbligatori");
        if (fine.isBefore(inizio)) throw new IllegalArgumentException("La fine non può precedere l'inizio");
        aggiornamenti = aggiornamenti == null ? List.of() : List.copyOf(aggiornamenti);
        if (aggiornamenti.size() > Validazione.MAX_AGGIORNAMENTI) {
            throw new IllegalArgumentException("Troppi aggiornamenti per una manutenzione");
        }
    }

    /** Pubblica una manutenzione: l'inizio non è nel passato, salvo una breve tolleranza. */
    public static Manutenzione programma(String id, String titolo, String motivo, List<String> componenti,
                                         Instant inizio, Instant fine, Instant ora) {
        var nuova = new Manutenzione(id, titolo, motivo, componenti, inizio, fine, List.of());
        nuova.verificaInizio(ora);
        nuova.verificaDurata();
        return nuova;
    }

    public StatoManutenzione stato(Instant ora) {
        if (ora.isBefore(inizio)) return StatoManutenzione.PROGRAMMATA;
        return ora.isBefore(fine) ? StatoManutenzione.IN_CORSO : StatoManutenzione.CONCLUSA;
    }

    /**
     * Prima dell'inizio si può cambiare tutto. Durante la manutenzione si può cambiare solo la fine. Una volta
     * conclusa non si cambia più nulla.
     */
    public Manutenzione modifica(String nuovoTitolo, String nuovoMotivo, List<String> nuoviComponenti,
                                 Instant nuovoInizio, Instant nuovaFine, Instant ora) {
        var stato = stato(ora);
        if (stato == StatoManutenzione.CONCLUSA) throw conclusa();
        var modificata = new Manutenzione(id, nuovoTitolo, nuovoMotivo, nuoviComponenti, nuovoInizio, nuovaFine,
                aggiornamenti);
        if (stato == StatoManutenzione.PROGRAMMATA) {
            modificata.verificaInizio(ora);
        } else if (!modificata.stessiDatiTranneLaFine(this)) {
            throw new OperazioneNonConsentitaException("Durante la manutenzione si può cambiare solo la fine");
        } else if (!nuovaFine.isAfter(ora)) {
            throw new IllegalArgumentException("La nuova fine deve essere successiva a questo momento");
        }
        modificata.verificaDurata();
        return modificata;
    }

    /** Aggiunge un messaggio a una manutenzione non conclusa. */
    public Manutenzione aggiorna(String testo, Instant ora) {
        if (stato(ora) == StatoManutenzione.CONCLUSA) throw conclusa();
        return conAggiornamento(testo, ora, inizio, fine);
    }

    /**
     * Chiude subito la manutenzione: la fine diventa {@code ora}. Se non era ancora iniziata, annullarla significa
     * concluderla senza durata. Un ultimo messaggio, se c'è, compare tra gli aggiornamenti.
     */
    public Manutenzione chiudi(String testoFinale, Instant ora) {
        if (stato(ora) == StatoManutenzione.CONCLUSA) throw conclusa();
        Instant nuovoInizio = inizio.isBefore(ora) ? inizio : ora;
        boolean conMessaggio = testoFinale != null && !testoFinale.isBlank();
        return conMessaggio ? conAggiornamento(testoFinale, ora, nuovoInizio, ora)
                : new Manutenzione(id, titolo, motivo, componenti, nuovoInizio, ora, aggiornamenti);
    }

    /** Forma pubblicata nei dati di stato. */
    public StatoPubblico.Manutenzione pubblico(Instant ora) {
        return new StatoPubblico.Manutenzione(id, titolo, motivo, componenti, inizio, fine, FinestraConservazione.FUSO.getId(),
                stato(ora).name(), aggiornamenti);
    }

    private Manutenzione conAggiornamento(String testo, Instant ora, Instant nuovoInizio, Instant nuovaFine) {
        if (aggiornamenti.size() >= Validazione.MAX_AGGIORNAMENTI) {
            throw new OperazioneNonConsentitaException("La manutenzione ha raggiunto il numero massimo di aggiornamenti");
        }
        var nuovi = new ArrayList<>(aggiornamenti);
        nuovi.add(new Aggiornamento(ora, Validazione.riga(testo, "Il testo", Validazione.LUNGHEZZA_TESTO)));
        return new Manutenzione(id, titolo, motivo, componenti, nuovoInizio, nuovaFine, nuovi);
    }

    /** Vero se titolo, motivo, servizi, inizio e fine sono quelli indicati. */
    public boolean corrispondeA(String titolo, String motivo, List<String> componenti, Instant inizio, Instant fine) {
        return this.titolo.equals(titolo) && this.motivo.equals(motivo) && this.componenti.equals(componenti)
                && this.inizio.equals(inizio) && this.fine.equals(fine);
    }

    private boolean stessiDatiTranneLaFine(Manutenzione altra) {
        return titolo.equals(altra.titolo) && motivo.equals(altra.motivo) && componenti.equals(altra.componenti)
                && inizio.equals(altra.inizio);
    }

    private void verificaInizio(Instant ora) {
        if (inizio.isBefore(ora.minus(TOLLERANZA_INIZIO))) {
            throw new IllegalArgumentException("L'inizio non può essere nel passato");
        }
    }

    private void verificaDurata() {
        if (!fine.isAfter(inizio)) throw new IllegalArgumentException("La fine deve essere successiva all'inizio");
        if (Duration.between(inizio, fine).compareTo(DURATA_MASSIMA) > 0) {
            throw new IllegalArgumentException("La manutenzione non può durare più di 7 giorni");
        }
    }

    private static OperazioneNonConsentitaException conclusa() {
        return new OperazioneNonConsentitaException("La manutenzione è conclusa e non si modifica più");
    }
}
