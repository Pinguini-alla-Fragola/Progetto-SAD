package it.unina.picus.richieste.interno.dominio;

import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.AzioneTrattativa;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Parte;

/**
 * Regole dello scambio di proposte di una richiesta (#398, decisione su #38): la prima proposta spetta al Banco, poi
 * ogni parte può sostituire la proposta corrente con una nuova; l'assenso spetta alla parte che non l'ha inviata. Chi
 * propone indica la proposta corrente che ha visto e chi assente il suo numero, così due risposte contemporanee non
 * si sovrascrivono: la seconda trova la proposta cambiata e riceve un conflitto.
 */
public final class TrattativaAppuntamento {
    private final UUID richiestaId;
    private final List<PropostaAppuntamento> proposte;

    /**
     * @param richiestaId richiesta
     * @param proposte proposte registrate della richiesta, in qualsiasi ordine
     */
    public TrattativaAppuntamento(UUID richiestaId, List<PropostaAppuntamento> proposte) {
        this.richiestaId = Objects.requireNonNull(richiestaId, "richiestaId");
        this.proposte = proposte.stream().sorted(Comparator.comparingInt(PropostaAppuntamento::numero)).toList();
    }

    /** {@return proposte dalla più recente} */
    public List<PropostaAppuntamento> dallaPiuRecente() {
        return proposte.reversed();
    }

    /** {@return proposta corrente, vuota prima della prima proposta} */
    public Optional<PropostaAppuntamento> corrente() {
        return proposte.stream().filter(PropostaAppuntamento::corrente).findFirst();
    }

    /**
     * Nuova proposta che sostituirà quella corrente.
     *
     * @param parte parte di chi propone
     * @param autoreId account di chi propone
     * @param inRispostaA numero della proposta corrente vista da chi propone, {@code null} se non ne vedeva una
     * @param dati dati validati
     * @param ora istante dell'invio
     * @return proposta da registrare al posto di quella corrente
     * @throws ConflittoRichiestaException se la prima proposta non viene dal Banco o la proposta corrente è cambiata
     */
    public PropostaAppuntamento proponi(Parte parte, UUID autoreId, Integer inRispostaA,
            PropostaAppuntamento.Dati dati, Instant ora) {
        Optional<PropostaAppuntamento> corrente = corrente();
        if (corrente.isEmpty() && parte != Parte.BANCO) {
            throw new ConflittoRichiestaException("La prima proposta spetta al Banco");
        }
        if (!Objects.equals(corrente.map(PropostaAppuntamento::numero).orElse(null), inRispostaA)) {
            throw new ConflittoRichiestaException("La proposta corrente è cambiata");
        }
        int numero = proposte.isEmpty() ? 1 : proposte.getLast().numero() + 1;
        return PropostaAppuntamento.nuova(richiestaId, numero, parte, autoreId, dati, ora);
    }

    /**
     * Assenso alla proposta corrente.
     *
     * @param parte parte di chi assente
     * @param accountId account di chi assente
     * @param numero numero della proposta vista da chi assente
     * @param ora istante dell'assenso
     * @return proposta accettata da registrare; vuota se l'assenso era già registrato
     * @throws ConflittoRichiestaException se la proposta non è quella corrente o l'ha inviata la stessa parte
     */
    public Optional<PropostaAppuntamento> assenti(Parte parte, UUID accountId, int numero, Instant ora) {
        PropostaAppuntamento corrente = corrente().filter(proposta -> proposta.numero() == numero)
                .orElseThrow(() -> new ConflittoRichiestaException("La proposta non è più quella corrente"));
        if (corrente.autore() == parte) {
            throw new ConflittoRichiestaException("L'assenso spetta all'altra parte");
        }
        return corrente.accettata() ? Optional.empty() : Optional.of(corrente.accettataDa(accountId, ora));
    }

    /**
     * Azioni che la parte può eseguire ora.
     *
     * @param parte parte dell'attore
     * @param aperta se la richiesta ammette ancora lo scambio
     * @return azioni ammesse, nessuna se lo scambio è chiuso
     */
    public Set<AzioneTrattativa> azioni(Parte parte, boolean aperta) {
        if (!aperta) {
            return Set.of();
        }
        Optional<PropostaAppuntamento> corrente = corrente();
        if (corrente.isEmpty()) {
            return parte == Parte.BANCO ? Set.of(AzioneTrattativa.PROPONI) : Set.of();
        }
        Set<AzioneTrattativa> azioni = EnumSet.of(AzioneTrattativa.PROPONI);
        if (corrente.get().autore() != parte && !corrente.get().accettata()) {
            azioni.add(AzioneTrattativa.ASSENTI);
        }
        return azioni;
    }
}
