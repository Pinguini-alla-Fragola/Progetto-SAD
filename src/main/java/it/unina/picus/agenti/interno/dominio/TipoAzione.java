package it.unina.picus.agenti.interno.dominio;

/**
 * Azioni che un assistente può preparare. Ognuna corrisponde a uno strumento con lo stesso nome e a un comando che
 * l'utente fa già dalle pagine di PICUS: l'assistente non ha comandi propri.
 */
public enum TipoAzione {
    /** Il Banco prende in carico una richiesta appena inviata. */
    PRENDI_IN_CARICO("prendi_in_carico", "Presa in carico di una richiesta"),
    /** Il Banco ricorda una comunicazione a chi non ne ha ancora confermato la lettura. */
    PROMEMORIA_LETTURA("promemoria_lettura", "Promemoria di lettura di una comunicazione"),
    /** Un erogatore risponde a una richiesta di disponibilità. */
    RISPONDI_DISPONIBILITA("rispondi_disponibilita", "Risposta a una richiesta di disponibilità"),
    /** Il Banco o l'erogatore assegnato danno l'assenso alla proposta di appuntamento dell'altra parte. */
    DAI_ASSENSO("dai_assenso", "Assenso a una proposta di appuntamento"),
    /** Il Banco o l'erogatore assegnato propongono una data per l'appuntamento. */
    PROPONI_APPUNTAMENTO("proponi_appuntamento", "Proposta di appuntamento"),
    /** Una OPT o un operatore confermano la lettura di una comunicazione del Banco. */
    CONFERMA_LETTURA("conferma_lettura", "Conferma di lettura di una comunicazione"),
    /** L'account segna come lette le notifiche arrivate fino alla preparazione. */
    SEGNA_NOTIFICHE_LETTE("segna_notifiche_lette", "Notifiche segnate come lette");

    private final String strumento;
    private final String etichetta;

    TipoAzione(String strumento, String etichetta) {
        this.strumento = strumento;
        this.etichetta = etichetta;
    }

    /** {@return nome dello strumento che la prepara} */
    public String strumento() {
        return strumento;
    }

    /** {@return nome dell'azione da mostrare negli elenchi} */
    public String etichetta() {
        return etichetta;
    }

    /**
     * {@return vero per l'azione che la persona completa nella pagina di PICUS prima di confermarla: la proposta di
     * appuntamento chiede luogo e indicazioni, che non passano dall'assistente}
     */
    public boolean daCompletare() {
        return this == PROPONI_APPUNTAMENTO;
    }

    /**
     * {@return vero per l'azione che parte senza conferma: segnare come lette le proprie notifiche non cambia nulla
     * per gli altri e resta nel registro delle operazioni}
     */
    public boolean immediata() {
        return this == SEGNA_NOTIFICHE_LETTE;
    }
}
