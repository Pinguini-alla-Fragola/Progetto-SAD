package it.unina.picus.richieste.api;

import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Scambio di proposte tra Banco ed erogatore assegnato. */
public interface ProposteAppuntamentoApi {
    void verificaAccesso(IdentitaAutenticata attore, UUID richiestaId);
    List<PropostaAppuntamento> elenco(IdentitaAutenticata attore, UUID richiestaId);
    PropostaAppuntamento proponi(IdentitaAutenticata attore, UUID richiestaId, DatiProposta dati);
    PropostaAppuntamento daiAssenso(IdentitaAutenticata attore, UUID richiestaId, UUID propostaId);
    RichiestaDettaglio conferma(IdentitaAutenticata attore, UUID richiestaId, UUID propostaId, RecapitoReferente recapito);

    enum Autore { BANCO, EROGATORE }
    enum Modalita { IN_PRESENZA, A_DISTANZA }
    enum Stato { ATTIVA, SOSTITUITA, ACCETTATA }

    record DatiProposta(Modalita modalita, Instant dataOra, String luogo, String link, String note) {}

    record RecapitoReferente(String nomeReferente, String cognomeReferente, String telefonoReferente) {}

    record PropostaAppuntamento(UUID id, Autore autore, Modalita modalita, Instant dataOra, String luogo,
                               String link, String note, Stato stato, Instant creataIl) {}
}
