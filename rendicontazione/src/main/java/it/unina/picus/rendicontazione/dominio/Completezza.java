package it.unina.picus.rendicontazione.dominio;

import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Completezza delle schede degli operatori in un trimestre, come la registra il servizio. Gli attesi sono gli
 * operatori attivi confermati da Utenze al momento della verifica più gli autori che hanno già inviato la scheda,
 * anche se ora revocati; ognuno conta una volta.
 *
 * <p>Il progressivo cresce di uno a ogni passaggio confermato fra completo e incompleto: dispari dopo un
 * completamento, pari dopo una riapertura. Così un trimestre che resta completo dopo una verifica in attesa non
 * produce un secondo avviso, e chi riceve gli eventi scarta quelli con un progressivo già superato.</p>
 *
 * @param trimestre trimestre verificato
 * @param stato esito dell'ultima verifica
 * @param attesi schede attese all'ultima verifica riuscita
 * @param ricevuti schede ricevute all'ultima verifica riuscita
 * @param progressivo passaggi confermati fra completo e incompleto
 * @param verificatoIl istante dei dati dell'ultima verifica riuscita; {@code null} se non è mai riuscita
 */
public record Completezza(Trimestre trimestre, StatoCompletezza stato, int attesi, int ricevuti, int progressivo,
        Instant verificatoIl) {

    /**
     * @param trimestre trimestre mai verificato
     * @return la completezza di partenza: incompleto, senza passaggi
     */
    public static Completezza iniziale(Trimestre trimestre) {
        return new Completezza(trimestre, StatoCompletezza.INCOMPLETO, 0, 0, 0, null);
    }

    /** {@return se l'ultimo passaggio confermato è un completamento} */
    public boolean completoConfermato() {
        return progressivo % 2 == 1;
    }

    /**
     * Applica il risultato di una verifica riuscita.
     *
     * @param attivi operatori attivi confermati da Utenze
     * @param autori operatori che hanno inviato la scheda del trimestre
     * @param istante istante a cui risalgono gli operatori attivi
     * @return la completezza aggiornata e, se lo stato confermato cambia, il passaggio da comunicare
     */
    public Verifica verificata(Set<UUID> attivi, Set<UUID> autori, Instant istante) {
        Set<UUID> attesi = new HashSet<>(attivi);
        attesi.addAll(autori);
        boolean completo = !attesi.isEmpty() && autori.containsAll(attesi);
        boolean cambia = completo != completoConfermato();
        int nuovoProgressivo = cambia ? progressivo + 1 : progressivo;
        Completezza aggiornata = new Completezza(trimestre,
                completo ? StatoCompletezza.COMPLETO : StatoCompletezza.INCOMPLETO, attesi.size(), autori.size(),
                nuovoProgressivo, istante);
        Optional<Passaggio> passaggio = cambia
                ? Optional.of(completo ? Passaggio.COMPLETATO : Passaggio.RIAPERTO)
                : Optional.empty();
        return new Verifica(aggiornata, passaggio);
    }

    /**
     * {@return se attesi, ricevuti e stato vengono da una verifica riuscita che nessun invio o evento successivo ha
     * rimesso in attesa}
     */
    public boolean confermata() {
        return stato != StatoCompletezza.IN_ATTESA_DI_VERIFICA && verificatoIl != null;
    }

    /** {@return la stessa completezza in attesa di una verifica, con gli ultimi numeri confermati} */
    public Completezza inAttesa() {
        return new Completezza(trimestre, StatoCompletezza.IN_ATTESA_DI_VERIFICA, attesi, ricevuti, progressivo,
                verificatoIl);
    }

    /**
     * @param inizio istante in cui è partita la lettura degli operatori attivi
     * @return se la completezza registrata viene da dati più recenti di quelli letti da {@code inizio}
     */
    public boolean superataDa(Instant inizio) {
        return verificatoIl != null && verificatoIl.isAfter(inizio);
    }

    /** Passaggio confermato fra completo e incompleto. */
    public enum Passaggio {
        /** Il trimestre diventa completo. */
        COMPLETATO,
        /** Un trimestre completo torna ad avere schede da ricevere. */
        RIAPERTO
    }

    /**
     * Esito di una verifica.
     *
     * @param completezza completezza da registrare
     * @param passaggio passaggio da comunicare, se lo stato confermato cambia
     */
    public record Verifica(Completezza completezza, Optional<Passaggio> passaggio) {}
}
