package it.unina.picus.registro.web;

import java.time.Instant;
import java.util.Optional;

import org.springframework.security.core.Authentication;

import it.unina.picus.registro.interno.dominio.EsitoOperazione;
import it.unina.picus.registro.interno.dominio.VoceRegistro;
import it.unina.picus.registro.web.PercorsiTracciati.ComandoRiconosciuto;

/**
 * Decide se e come annotare un comando concluso, dall'autenticazione prima e dopo la richiesta e dallo stato della
 * risposta.
 *
 * <ul>
 *   <li>Un comando con sessione si annota solo per un utente autenticato, che è l'account della voce: senza sessione
 *   la richiesta è respinta e annotarla aprirebbe una scrittura per ogni richiesta anonima.</li>
 *   <li>Un comando pubblico si annota sempre, con l'account della sessione se c'è.</li>
 *   <li>Un accesso riesce solo se termina con una nuova autenticazione, che diventa l'account della voce; altrimenti
 *   è negato e non indica alcun account, nemmeno l'email digitata.</li>
 * </ul>
 */
final class AnnotazioneComando {

    private AnnotazioneComando() {
    }

    /**
     * Voce per un comando concluso.
     *
     * @param comando comando riconosciuto
     * @param prima autenticazione all'arrivo della richiesta
     * @param dopo autenticazione alla fine della richiesta
     * @param stato stato HTTP della risposta
     * @param indirizzoIp indirizzo del client
     * @param istante istante di arrivo della richiesta
     * @return voce da registrare; vuota se il comando non va annotato
     */
    static Optional<VoceRegistro> voce(ComandoRiconosciuto comando, Authentication prima, Authentication dopo,
            int stato, String indirizzoIp, Instant istante) {
        EsitoOperazione esito = EsitoOperazione.daStato(stato);
        Optional<AttoreRichiesta> attore = AttoreRichiesta.da(prima);
        return switch (comando.operazione().tracciamento()) {
            case CON_SESSIONE -> attore.map(account -> voce(comando, account, esito, indirizzoIp, istante));
            case ANCHE_SENZA_SESSIONE -> Optional.of(voce(comando, attore.orElse(null), esito, indirizzoIp, istante));
            case ACCESSO -> Optional.of(accesso(comando, prima, dopo, esito, indirizzoIp, istante));
        };
    }

    private static VoceRegistro accesso(ComandoRiconosciuto comando, Authentication prima, Authentication dopo,
            EsitoOperazione esito, String indirizzoIp, Instant istante) {
        // Confronto per identità: un accesso riuscito sostituisce l'autenticazione con un oggetto nuovo, mentre una
        // richiesta respinta prima del login (per esempio senza token CSRF) lascia quella che c'era.
        Optional<AttoreRichiesta> nuovo = dopo == prima ? Optional.empty() : AttoreRichiesta.da(dopo);
        EsitoOperazione esitoAccesso = esito == EsitoOperazione.RIUSCITA && nuovo.isEmpty()
                ? EsitoOperazione.NEGATA : esito;
        return voce(comando, nuovo.orElse(null), esitoAccesso, indirizzoIp, istante);
    }

    private static VoceRegistro voce(ComandoRiconosciuto comando, AttoreRichiesta attore, EsitoOperazione esito,
            String indirizzoIp, Instant istante) {
        return new VoceRegistro(istante, comando.operazione().codice(), esito,
                attore == null ? null : attore.accountId(), attore == null ? null : attore.ruolo(),
                indirizzoIp, comando.risorsa());
    }
}
