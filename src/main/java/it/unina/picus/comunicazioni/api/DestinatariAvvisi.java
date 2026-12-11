package it.unina.picus.comunicazioni.api;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Porta fornita dal modulo proprietario del contatto: verifica i riferimenti degli avvisi e indica i contatti che
 * aspettano ancora una risposta.
 */
public interface DestinatariAvvisi {
    /**
     * Verifica che pratica e destinatario coincidano con quelli immutabili del contatto e ne restituisce i riferimenti
     * da conservare nell'avviso.
     * @param richiestaId pratica indicata nell'avviso
     * @param contattoId contatto che genera l'avviso
     * @param destinatarioId account a cui consegnare
     * @return misura e comune della pratica, vuoto se i riferimenti non sono coerenti con il contatto esistente
     */
    Optional<RiferimentoPratica> riferimento(UUID richiestaId, UUID contattoId, UUID destinatarioId);

    /**
     * Contatti di disponibilità indirizzati all'account che aspettano ancora la sua risposta: l'elenco degli avvisi li
     * include anche quando la loro notifica è più vecchia del tetto dell'elenco.
     *
     * @param destinatarioId account destinatario
     * @return identificativi dei contatti in attesa di risposta
     */
    Set<UUID> contattiInAttesa(UUID destinatarioId);
}
