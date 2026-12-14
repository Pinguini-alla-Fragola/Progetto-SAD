package it.unina.picus.agenti.interno.applicazione;

import java.util.Set;

import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Chi chiama uno strumento: l'account verificato a questa chiamata, il collegamento da cui arriva e gli ambiti che
 * l'utente ha concesso all'assistente.
 *
 * @param identita account verificato, con il ruolo corrente
 * @param collegamento identificativo del collegamento
 * @param clientId indirizzo del documento del client
 * @param ambiti ambiti concessi
 * @param indirizzoIp indirizzo da cui arriva la chiamata; {@code null} se non noto
 * @param confermaInChat se il client sa chiedere una conferma nella chat (elicitation in forma di modulo)
 */
public record ChiamataAssistente(IdentitaAutenticata identita, String collegamento, String clientId,
        Set<Ambito> ambiti, String indirizzoIp, boolean confermaInChat) {

    public ChiamataAssistente {
        ambiti = Set.copyOf(ambiti);
    }

    /** Chiamata da un client che non sa chiedere conferme nella chat. */
    public ChiamataAssistente(IdentitaAutenticata identita, String collegamento, String clientId, Set<Ambito> ambiti,
            String indirizzoIp) {
        this(identita, collegamento, clientId, ambiti, indirizzoIp, false);
    }

    /**
     * @param inChat se il client sa chiedere una conferma nella chat
     * @return la stessa chiamata con questa capacità del client
     */
    public ChiamataAssistente conConfermaInChat(boolean inChat) {
        return new ChiamataAssistente(identita, collegamento, clientId, ambiti, indirizzoIp, inChat);
    }

    /**
     * @param ambito ambito richiesto
     * @return {@code true} se l'utente l'ha concesso
     */
    public boolean concede(Ambito ambito) {
        return ambiti.contains(ambito);
    }
}
