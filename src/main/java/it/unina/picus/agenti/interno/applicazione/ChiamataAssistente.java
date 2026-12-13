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
 */
public record ChiamataAssistente(IdentitaAutenticata identita, String collegamento, String clientId,
        Set<Ambito> ambiti, String indirizzoIp) {

    public ChiamataAssistente {
        ambiti = Set.copyOf(ambiti);
    }

    /**
     * @param ambito ambito richiesto
     * @return {@code true} se l'utente l'ha concesso
     */
    public boolean concede(Ambito ambito) {
        return ambiti.contains(ambito);
    }
}
