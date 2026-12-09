package it.unina.picus.richieste.interno.dominio;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Porta di persistenza delle proposte di appuntamento. Le scritture vanno eseguite con la richiesta bloccata nella
 * transazione chiamante: il lock ordina le risposte contemporanee e un indice unico garantisce comunque una sola
 * proposta corrente.
 */
public interface ProposteRepository {

    /**
     * @param richiestaId richiesta
     * @return proposte della richiesta, in ordine di numero
     */
    List<PropostaAppuntamento> elenco(UUID richiestaId);

    /**
     * Segna come superata la proposta corrente, se c'è, e registra la nuova proposta corrente.
     *
     * @param nuova proposta in attesa con il numero successivo all'ultimo
     */
    void sostituisciCorrente(PropostaAppuntamento nuova);

    /**
     * Registra l'assenso alla proposta corrente.
     *
     * @param accettata proposta con istante e autore dell'assenso
     */
    void registraAssenso(PropostaAppuntamento accettata);

    /**
     * Legge le proposte correnti delle richieste In programmazione assegnate all'erogatore, con la data proposta nel
     * periodo, in ordine di data e ora.
     *
     * @param erogatoreId erogatore assegnato
     * @param dal primo istante compreso
     * @param al istante escluso, successivo a {@code dal}
     * @return una proposta per richiesta, la corrente
     */
    List<PropostaAppuntamento> correntiDellErogatore(UUID erogatoreId, Instant dal, Instant al);
}
