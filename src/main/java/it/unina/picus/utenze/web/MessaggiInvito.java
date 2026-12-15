package it.unina.picus.utenze.web;

import it.unina.picus.utenze.interno.applicazione.ConsegnaLinkAttivazione.Esito;

/** Testi con cui il Banco legge l'esito della consegna di un link di attivazione, uguali per OPT e Operatori. */
final class MessaggiInvito {

    private MessaggiInvito() {
    }

    /**
     * Testo dopo la creazione di un account.
     *
     * @param esito esito della consegna del link
     * @param registrazione frase che dice cosa è stato registrato, per esempio «Operatore creato»
     */
    static String allaCreazione(Esito esito, String registrazione) {
        return switch (esito) {
            case INVIATO -> registrazione + ": link di attivazione inviato.";
            case SIMULATO -> registrazione + ". Email non inviata: in questa demo la posta è spenta.";
            case NON_RIUSCITO -> registrazione + ", ma l'email non è partita: reinvia il link dall'elenco Account.";
        };
    }

    /** Testo dopo il reinvio riuscito di un link; il fallimento ha una risposta d'errore a parte. */
    static String alReinvio(Esito esito) {
        return esito == Esito.SIMULATO
                ? "Link creato. Email non inviata: in questa demo la posta è spenta."
                : "Nuovo link di attivazione inviato.";
    }

    /**
     * Frase sul nuovo link di attivazione partito dopo un cambio di email o una riattivazione, da aggiungere all'esito.
     *
     * @param esito esito della consegna, {@code null} se non è partito nessun link
     * @return frase che inizia con uno spazio, oppure vuota
     */
    static String nuovoLink(Esito esito) {
        if (esito == null) {
            return "";
        }
        return switch (esito) {
            case INVIATO -> " Nuovo link di attivazione inviato.";
            case SIMULATO -> " Nuovo link di attivazione creato, ma in questa demo la posta è spenta.";
            case NON_RIUSCITO -> " Il nuovo link però non è partito: reinvialo dall'elenco Account.";
        };
    }

    /** Testo quando il link è stato rigenerato ma la posta non ha accettato l'invio. */
    static final String REINVIO_NON_RIUSCITO =
            "Invio email di attivazione non riuscito. Verifica la configurazione SMTP e riprova.";
}
