package it.unina.picus.agenti.interno.dominio;

/**
 * Dove l'utente conferma le azioni che non hanno testi da scrivere. Lo sceglie il Banco per tutti.
 */
public enum ModalitaConferma {
    /** Nella chat dell'assistente, quando il client sa chiedere una conferma (elicitation); altrimenti in PICUS. */
    CHAT,
    /** Sempre in PICUS, dalle notifiche o dalla scheda «Assistenti AI». */
    PICUS
}
