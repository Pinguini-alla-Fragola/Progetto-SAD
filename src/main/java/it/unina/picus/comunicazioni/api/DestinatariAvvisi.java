package it.unina.picus.comunicazioni.api;

import java.util.Optional;
import java.util.UUID;

/** Porta di verifica dei riferimenti, fornita dal modulo proprietario del contatto. */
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
}
