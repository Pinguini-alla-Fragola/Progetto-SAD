package it.unina.picus.monitoraggio.interno.dominio;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Dati che l'operatore dichiara una volta e che la scheda successiva propone di nuovo. Arrivano dal client e possono
 * mancare finché {@link RegoleScheda} non li ha controllati.
 *
 * @param luogoNascita comune o stato di nascita
 * @param dataNascita data di nascita
 * @param tipologia figura professionale
 * @param contratto tipologia contrattuale
 * @param livello livello di inquadramento; facoltativo per i contratti non dipendenti
 * @param costoOrario costo orario lordo in euro, con al massimo due decimali
 */
public record Inquadramento(String luogoNascita, LocalDate dataNascita, TipologiaOperatore tipologia,
        TipologiaContratto contratto, Livello livello, BigDecimal costoOrario) {}
