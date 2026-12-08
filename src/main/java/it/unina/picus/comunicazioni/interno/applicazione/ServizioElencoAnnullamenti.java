package it.unina.picus.comunicazioni.interno.applicazione;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.DestinatarioMisura;
import it.unina.picus.comunicazioni.api.ElencoAnnullamentiApi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAnnullamenti;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAnnullamenti.ParolaCercata;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.RicercaTestuale;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Elenco degli avvisi di annullamento dell'account: conteggi e pagina in due letture, qualunque sia la pagina. Le OPT
 * richiedenti si cercano solo nell'elenco del Banco, l'unico che le vede.
 */
@Service
@Transactional(readOnly = true)
class ServizioElencoAnnullamenti implements ElencoAnnullamentiApi {
    /** Etichette dei destinatari scritte nelle righe: la ricerca libera trova anche queste. */
    private static final Map<DestinatarioMisura, String> ETICHETTE = Map.of(
            DestinatarioMisura.PERSONA, "Persona", DestinatarioMisura.NUCLEO, "Nucleo familiare");

    private final ArchivioAnnullamenti archivio;
    private final ConsultazioneCatalogoApi catalogo;
    private final NomiAccountApi nomiAccount;

    ServizioElencoAnnullamenti(ArchivioAnnullamenti archivio, ConsultazioneCatalogoApi catalogo,
            NomiAccountApi nomiAccount) {
        this.archivio = archivio;
        this.catalogo = catalogo;
        this.nomiAccount = nomiAccount;
    }

    @Override
    public ElencoAnnullamenti elenco(IdentitaAutenticata attore, RicercaAnnullamenti ricerca) {
        ControlloAccesso.richiedi(attore != null && attore.accountId() != null && attore.ruolo() != null,
                "Identità verificata obbligatoria");
        List<ParolaCercata> parole = parole(ricerca.testo(), attore.ruolo() == RuoloUtente.BANCO);
        ConteggiAnnullamenti conteggi = archivio.conta(attore.accountId(), parole);
        long totale = conteggi.di(ricerca.filtro());
        // Una pagina oltre l'ultima resta vuota con il totale: la pagina web torna all'ultima.
        var elementi = totale <= ricerca.pagina().primo() ? List.<AvvisoAnnullamento>of()
                : archivio.pagina(attore.accountId(), parole, ricerca.filtro(), ricerca.pagina());
        return new ElencoAnnullamenti(Pagina.di(elementi, ricerca.pagina(), totale), conteggi);
    }

    private List<ParolaCercata> parole(String testo, boolean conOpt) {
        return RicercaTestuale.termini(testo).stream().map(parola -> new ParolaCercata(parola,
                catalogo.cercaComuniPerNome(parola),
                conOpt ? nomiAccount.cercaPerNome(parola, RuoloUtente.OPT) : Set.of(),
                Arrays.stream(DestinatarioMisura.values())
                        .filter(destinatario -> RicercaTestuale.contieneParola(ETICHETTE.get(destinatario), parola))
                        .collect(Collectors.toUnmodifiableSet()))).toList();
    }
}
