package it.unina.picus.richieste.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.richieste.api.ArchivioEsitiApi;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.interno.dominio.FiltroArchivio;
import it.unina.picus.richieste.interno.dominio.FiltroRichieste;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaRepository;
import it.unina.picus.richieste.interno.dominio.StatiPratica;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.shared.Pagina;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;

/**
 * Archivio degli esiti del Banco (#394, #395). La data dell'esito è quella della transizione che ha portato la
 * pratica nello stato attuale, salvata sulla pratica: filtro e ordine si applicano a tutto l'archivio con un indice.
 */
@Service
@Transactional(readOnly = true)
class ServizioArchivioEsiti implements ArchivioEsitiApi {
    private final RichiestaRepository repository;
    private final ParoleCercate paroleCercate;
    private final ProiezioniRichiesta proiezioni;
    private final ConservazioneTitolari conservazione;
    private final Clock clock;

    /**
     * Crea il caso d'uso dell'archivio.
     *
     * @param repository persistenza delle richieste
     * @param catalogo nomi di misure e comuni, per la ricerca
     * @param nomiAccount ricerca delle OPT per nome
     * @param proiezioni sintesi e dettagli mostrati, con i nomi delle misure
     * @param conservazione OPT con i dati oltre il periodo di conservazione
     * @param clock istante della consultazione
     */
    public ServizioArchivioEsiti(RichiestaRepository repository, ConsultazioneCatalogoApi catalogo,
            NomiAccountApi nomiAccount, ProiezioniRichiesta proiezioni, ConservazioneTitolari conservazione,
            Clock clock) {
        this.repository = repository;
        this.paroleCercate = new ParoleCercate(catalogo, nomiAccount);
        this.proiezioni = proiezioni;
        this.conservazione = conservazione;
        this.clock = clock;
    }

    @Override
    public ElencoArchivio archivio(IdentitaAutenticata attore, RicercaArchivio ricerca) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        Objects.requireNonNull(ricerca, "ricerca");
        if (ricerca.esito() != null && !StatiPratica.di(ricerca.esito()).esito()) {
            throw new DatiRichiestaNonValidiException(Map.of("esito", "Filtro non valido"));
        }
        var parole = paroleCercate.corrispondenze(ricerca.testo(), true);
        Instant dal = inizio(ricerca.dal());
        Instant al = inizio(ricerca.al() == null ? null : ricerca.al().plusDays(1));
        var scaduti = conservazione.datiScadutiFinoA(clock.instant());
        // Le pillole contano ogni esito con le stesse parole e lo stesso periodo, qualunque sia quello scelto.
        var ogniEsito = new FiltroArchivio(new FiltroRichieste(null, parole, ricerca.piuRecentiPrima()), dal, al,
                scaduti);
        if (ogniEsito.senzaRisultati()) {
            return new ElencoArchivio(Pagina.vuota(ricerca.pagina()), ConteggiArchivio.NESSUNO);
        }
        var conteggi = ConteggiArchivio.di(repository.contaArchivioPerEsito(ogniEsito));
        var filtro = new FiltroArchivio(new FiltroRichieste(ricerca.esito(), parole, ricerca.piuRecentiPrima()),
                dal, al, scaduti);
        var pagina = Pagina.letta(repository.archivioEsiti(filtro, ricerca.pagina()), ricerca.pagina(),
                () -> conteggi.di(ricerca.esito())).mapElenco(proiezioni::vociArchivio);
        return new ElencoArchivio(pagina, conteggi);
    }

    private static Instant inizio(LocalDate giorno) {
        return giorno == null ? null : giorno.atStartOfDay(OraDiRoma.FUSO).toInstant();
    }
}
