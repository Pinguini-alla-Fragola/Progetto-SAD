package it.unina.picus.richieste.api;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Proposte di appuntamento scambiate tra il Banco e l'erogatore assegnato prima della conferma dell'accordo (#398,
 * decisione su #38). Il Banco invia la prima proposta dopo l'assegnazione; l'altra parte assente oppure invia una
 * controproposta che sostituisce quella corrente. Resta una sola proposta corrente e la richiesta resta In
 * programmazione: l'assenso non è la conferma, che spetta solo al Banco con
 * {@link CoordinamentoRichiesteApi#confermaAccordo}. La OPT richiedente non partecipa allo scambio.
 */
public interface ProposteAppuntamentoApi {

    /**
     * Legge lo scambio della richiesta come lo vede l'attore.
     *
     * @param attore identità verificata del Banco o dell'erogatore assegnato
     * @param richiestaId richiesta
     * @return proposte dalla più recente, con le azioni ammesse all'attore
     * @throws SecurityException se l'attore non è il Banco né l'erogatore assegnato
     * @throws RisorsaRichiesteNonTrovataException se la richiesta non esiste
     */
    Trattativa consulta(IdentitaAutenticata attore, UUID richiestaId);

    /**
     * Invia una proposta che sostituisce quella corrente e la notifica all'altra parte.
     *
     * @param attore identità verificata del Banco o dell'erogatore assegnato
     * @param richiestaId richiesta In programmazione
     * @param proposta dati della proposta e revisione dello scambio vista dall'attore
     * @return scambio aggiornato
     * @throws SecurityException se l'attore non è il Banco né l'erogatore assegnato
     * @throws RisorsaRichiesteNonTrovataException se la richiesta non esiste
     * @throws ConflittoRichiestaException se la richiesta non è In programmazione, se la prima proposta non viene
     *                                     dal Banco, se lo scambio è cambiato dopo la lettura dell'attore (una nuova
     *                                     proposta o un assenso) o se la misura non ammette più l'appuntamento a
     *                                     distanza
     * @throws DatiRichiestaNonValidiException se un campo non è valido o la modalità non è quella dell'assegnazione
     * @throws OscuramentoNonDisponibileException se le preferenze non si possono oscurare: la proposta non si registra
     */
    Trattativa proponi(IdentitaAutenticata attore, UUID richiestaId, NuovaProposta proposta);

    /**
     * Prepara una proposta da registrare più tardi: i controlli e l'oscuramento delle preferenze avvengono subito, la
     * registrazione solo con {@link PropostaPronta#registra}. Serve a chi registra dentro una propria transazione, che
     * così non resta aperta mentre risponde il servizio di oscuramento.
     *
     * @param attore identità verificata del Banco o dell'erogatore assegnato
     * @param richiestaId richiesta In programmazione
     * @param proposta dati della proposta e revisione dello scambio vista dall'attore
     * @return proposta pronta; la registrazione ripete i controlli di {@link #proponi}
     * @throws SecurityException se l'attore non è il Banco né l'erogatore assegnato
     * @throws RisorsaRichiesteNonTrovataException se la richiesta non esiste
     * @throws ConflittoRichiestaException come in {@link #proponi}
     * @throws DatiRichiestaNonValidiException se un campo non è valido o la modalità non è quella dell'assegnazione
     * @throws OscuramentoNonDisponibileException se le preferenze non si possono oscurare
     */
    PropostaPronta prepara(IdentitaAutenticata attore, UUID richiestaId, NuovaProposta proposta);

    /** Proposta con le preferenze già trattate, da registrare. */
    @FunctionalInterface
    interface PropostaPronta {

        /**
         * Registra la proposta e la notifica all'altra parte, con gli stessi controlli ed errori di
         * {@link ProposteAppuntamentoApi#proponi}.
         *
         * @return scambio aggiornato
         * @throws OscuramentoNonDisponibileException se il Banco ha riattivato l'oscuramento dopo la preparazione: la
         *                                            proposta non si registra e va preparata di nuovo
         */
        Trattativa registra();
    }

    /**
     * Registra l'assenso alla proposta corrente dell'altra parte e lo notifica a chi l'ha inviata. Un assenso
     * ripetuto non cambia nulla.
     *
     * @param attore identità verificata del Banco o dell'erogatore assegnato
     * @param richiestaId richiesta In programmazione
     * @param numero numero della proposta a cui si assente
     * @return scambio aggiornato
     * @throws SecurityException se l'attore non è il Banco né l'erogatore assegnato
     * @throws RisorsaRichiesteNonTrovataException se la richiesta non esiste
     * @throws ConflittoRichiestaException se la richiesta non è In programmazione, se la proposta non è più quella
     *                                     corrente o se l'ha inviata l'attore stesso
     */
    Trattativa assenti(IdentitaAutenticata attore, UUID richiestaId, int numero);

    /** Modalità dell'appuntamento, la stessa della conferma dell'accordo. */
    enum Modalita {
        /** Incontro in una sede, con il luogo indicato nella proposta. */
        IN_PRESENZA,
        /** Incontro a distanza, solo se l'assegnazione e la misura lo consentono. */
        A_DISTANZA
    }

    /** Parti dello scambio. */
    enum Parte {
        /** Banco di coordinamento, che invia la prima proposta e conferma l'accordo. */
        BANCO,
        /** Erogatore assegnato alla richiesta. */
        EROGATORE
    }

    /** Stato di una proposta. */
    enum StatoProposta {
        /** Proposta corrente in attesa della risposta dell'altra parte. */
        IN_ATTESA,
        /** Proposta corrente a cui l'altra parte ha dato l'assenso; il Banco può confermare l'accordo. */
        ACCETTATA,
        /** Sostituita da una proposta successiva: non è più modificabile né accettabile. */
        SUPERATA
    }

    /** Azioni che l'attore può eseguire sullo scambio. */
    enum AzioneTrattativa {
        /** Inviare una proposta, la prima o una che sostituisce quella corrente. */
        PROPONI,
        /** Dare l'assenso alla proposta corrente dell'altra parte. */
        ASSENTI
    }

    /**
     * Dati di una nuova proposta.
     *
     * @param revisione revisione dello scambio letta dall'attore ({@link Trattativa#revisione()}), 0 se non c'erano
     *                  proposte
     * @param modalita modalità, che deve corrispondere all'ambito dell'assegnazione
     * @param dataOra data e ora proposte, non ancora passate
     * @param luogo luogo dell'incontro, obbligatorio in presenza e assente a distanza
     * @param preferenze preferenze organizzative facoltative, fino a 500 caratteri; con l'oscuramento attivo i dati
     *                   personali si salvano sostituiti da segnaposto, altrimenti non sono ammessi identificativi delle
     *                   persone assistite
     */
    record NuovaProposta(int revisione, Modalita modalita, Instant dataOra, String luogo, String preferenze) {}

    /**
     * Proposta dello scambio. Non contiene gli account di chi l'ha inviata o accettata, solo la parte.
     *
     * @param numero progressivo nella richiesta, da 1
     * @param autore parte che l'ha inviata
     * @param modalita modalità proposta
     * @param dataOra data e ora proposte
     * @param luogo luogo dell'incontro, solo in presenza
     * @param preferenze preferenze organizzative come salvate, oscurate se l'oscuramento era attivo; {@code null} se
     *                   non indicate
     * @param propostaIl istante dell'invio
     * @param stato stato della proposta
     * @param accettataIl istante dell'assenso, se c'è
     */
    record Proposta(int numero, Parte autore, Modalita modalita, Instant dataOra, String luogo, String preferenze,
            Instant propostaIl, StatoProposta stato, Instant accettataIl) {}

    /**
     * Scambio di una richiesta come lo vede l'attore.
     *
     * @param richiestaId richiesta
     * @param parte parte dell'attore
     * @param aperta se la richiesta è In programmazione e lo scambio può continuare
     * @param modalita modalità ammessa dall'assegnazione, {@code null} se lo scambio è chiuso
     * @param revisione revisione dello scambio, che cresce a ogni proposta e a ogni assenso: chi propone la rimanda
     *                  e, se nel frattempo è cambiata, riceve un conflitto
     * @param proposte proposte dalla più recente
     * @param azioni azioni ammesse all'attore in questo momento
     */
    record Trattativa(UUID richiestaId, Parte parte, boolean aperta, Modalita modalita, int revisione,
            List<Proposta> proposte, Set<AzioneTrattativa> azioni) {

        /** Copie immutabili di proposte e azioni. */
        public Trattativa {
            proposte = List.copyOf(proposte);
            azioni = Set.copyOf(azioni);
        }
    }
}
