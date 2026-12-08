package it.unina.picus.comunicazioni.interno.applicazione;

import java.util.UUID;

import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Account che il Banco può scegliere per un invio a un gruppo.
 *
 * @param id identificativo dell'account
 * @param nome nome mostrato nell'elenco
 * @param tipo {@link RuoloUtente#OPT} o {@link RuoloUtente#OPERATORE}
 * @param comune comune della sede della OPT o del territorio dell'operatore, {@code null} se non è noto
 */
public record AccountSelezionabile(UUID id, String nome, RuoloUtente tipo, String comune) {}
