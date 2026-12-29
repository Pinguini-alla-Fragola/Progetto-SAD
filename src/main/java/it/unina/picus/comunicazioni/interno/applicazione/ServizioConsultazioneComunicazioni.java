package it.unina.picus.comunicazioni.interno.applicazione;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.Riscontro;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni.RicezioneDestinatario;
import it.unina.picus.comunicazioni.interno.dominio.ComunicazioneSalvata;
import it.unina.picus.comunicazioni.interno.dominio.FileSalvato;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAccessoComunicazione;
import it.unina.picus.shared.Pagina;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.NomiAccountApi.ProfiloAccount;

/**
 * Restituisce le comunicazioni a chi può vederle. Il permesso si controlla prima di cercare la comunicazione:
 * chi non è autorizzato riceve sempre lo stesso diniego, così non scopre se una comunicazione esiste.
 */
@Service
@Transactional(readOnly = true)
class ServizioConsultazioneComunicazioni implements ConsultazioneComunicazioni {

    private final ArchivioComunicazioni archivio;
    private final NomiAccountApi nomiAccount;

    private static final String DESTINATARIO_NON_DISPONIBILE = "Destinatario non disponibile";

    ServizioConsultazioneComunicazioni(ArchivioComunicazioni archivio, NomiAccountApi nomiAccount) {
        this.archivio = archivio;
        this.nomiAccount = nomiAccount;
    }

    @Override
    public Pagina<ComunicazioneSalvata> inviate(IdentitaAutenticata attore, RichiestaElenco richiesta) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        NormalizzatoreFiltro.ElencoRichiesto elenco = NormalizzatoreFiltro.normalizza(richiesta);
        return archivio.elencoInviate(elenco.filtro(), elenco.paginazione());
    }

    @Override
    public Pagina<ComunicazioneSalvata> ricevute(IdentitaAutenticata attore, RichiestaElenco richiesta) {
        RegoleAccessoComunicazione.verificaPossibileDestinatario(attore);
        NormalizzatoreFiltro.ElencoRichiesto elenco = NormalizzatoreFiltro.normalizza(richiesta);
        return archivio.elencoRicevute(attore.accountId(), elenco.filtro(), elenco.paginazione());
    }

    @Override
    public ComunicazioneSalvata consulta(IdentitaAutenticata attore, UUID comunicazioneId) {
        RegoleAccessoComunicazione.verificaConsultazione(attore, relazione(attore, comunicazioneId));
        return archivio.cerca(comunicazioneId, attore.accountId())
                .orElseThrow(RisorsaComunicazioniNonTrovataException::new);
    }

    /** {@inheritDoc} */
    @Override
    public List<Riscontro> elencoRiscontri(IdentitaAutenticata attore, UUID comunicazioneId) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        List<RicezioneDestinatario> ricezioni = archivio.ricezioni(comunicazioneId)
                .orElseThrow(RisorsaComunicazioniNonTrovataException::new);
        Set<UUID> destinatari = ricezioni.stream().map(RicezioneDestinatario::destinatarioId)
                .collect(Collectors.toSet());
        Map<UUID, ProfiloAccount> profili = nomiAccount.profili(destinatari);
        return ricezioni.stream().map(ricezione -> riscontro(ricezione, profili.get(ricezione.destinatarioId())))
                .sorted(Comparator.comparing(Riscontro::nomeVisualizzato, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(Riscontro::destinatarioId))
                .toList();
    }

    private static Riscontro riscontro(RicezioneDestinatario ricezione, ProfiloAccount profilo) {
        if (profilo == null) {
            return new Riscontro(ricezione.destinatarioId(), DESTINATARIO_NON_DISPONIBILE, null, null,
                    ricezione.confermataIl());
        }
        return new Riscontro(ricezione.destinatarioId(), profilo.nome(), profilo.ruolo(), profilo.comune(),
                ricezione.confermataIl());
    }

    @Override
    public FileSalvato scarica(IdentitaAutenticata attore, UUID allegatoId) {
        verificaAccessoAllegato(attore, allegatoId);
        return archivio.allegato(allegatoId).orElseThrow(RisorsaComunicazioniNonTrovataException::new);
    }

    @Override
    public void verificaAccessoAllegato(IdentitaAutenticata attore, UUID allegatoId) {
        Set<UUID> destinatari = archivio.comunicazioneDellAllegato(allegatoId)
                .map(comunicazioneId -> relazione(attore, comunicazioneId)).orElse(Set.of());
        RegoleAccessoComunicazione.verificaConsultazione(attore, destinatari);
    }

    /** L'account di chi chiede, se è tra i destinatari: basta a decidere l'accesso senza leggerli tutti. */
    private Set<UUID> relazione(IdentitaAutenticata attore, UUID comunicazioneId) {
        return attore == null ? Set.of() : archivio.destinatarioTra(comunicazioneId, attore.accountId());
    }
}
