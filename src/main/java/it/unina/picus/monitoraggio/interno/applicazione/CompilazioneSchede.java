package it.unina.picus.monitoraggio.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.monitoraggio.interno.dominio.Anagrafica;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchede;
import it.unina.picus.monitoraggio.interno.dominio.CatalogoFigure;
import it.unina.picus.monitoraggio.interno.dominio.ConflittoMonitoraggioException;
import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti;
import it.unina.picus.monitoraggio.interno.dominio.DatiScheda;
import it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException;
import it.unina.picus.monitoraggio.interno.dominio.FiguraProfessionale;
import it.unina.picus.monitoraggio.interno.dominio.FinestraCorrezioni;
import it.unina.picus.monitoraggio.interno.dominio.FinestreRettifica;
import it.unina.picus.monitoraggio.interno.dominio.Inquadramento;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.RegoleScheda;
import it.unina.picus.monitoraggio.interno.dominio.Scheda;
import it.unina.picus.monitoraggio.interno.dominio.SchedaSintesi;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.VersioneScheda;
import it.unina.picus.utenze.api.AnagraficheOperatoriApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Compilazione della scheda trimestrale da parte di operatori e OPT: modulo, primo invio e rettifiche. Ogni account
 * invia una sola scheda per trimestre. Il primo invio vale per l'ultimo trimestre concluso; uno precedente rimasto
 * senza scheda si recupera solo mentre il Banco tiene aperte le rettifiche, che servono anche a correggere quelli già
 * inviati. L'operatore invia con l'anagrafica registrata dal Banco, che resta quella dell'invio anche se il profilo
 * cambia dopo. Le figure professionali si scelgono fra quelle attive nell'elenco del Banco; una rettifica tiene anche
 * quelle che la scheda dichiarava, se nel frattempo il Banco le ha disattivate.
 */
@Service
public class CompilazioneSchede {

    private final ArchivioSchede archivio;
    private final CatalogoFigure catalogo;
    private final FinestreRettifica finestre;
    private final AnagraficheOperatoriApi anagrafiche;
    private final AvvisoSchedeComplete avviso;
    private final SegnaliMonitoraggio segnali;
    private final CalendarioMonitoraggio calendario;
    private final Clock orologio;

    CompilazioneSchede(ArchivioSchede archivio, CatalogoFigure catalogo, FinestreRettifica finestre,
            AnagraficheOperatoriApi anagrafiche, AvvisoSchedeComplete avviso, SegnaliMonitoraggio segnali,
            CalendarioMonitoraggio calendario, Clock orologio) {
        this.archivio = archivio;
        this.catalogo = catalogo;
        this.finestre = finestre;
        this.anagrafiche = anagrafiche;
        this.avviso = avviso;
        this.segnali = segnali;
        this.calendario = calendario;
        this.orologio = orologio;
    }

    /**
     * @param attore identità verificata di un operatore o di un'OPT
     * @param scelto trimestre da compilare o da riaprire; {@code null} per l'ultimo concluso
     * @return modulo del trimestre, con la scheda già inviata se c'è
     * @throws SecurityException se l'attore non è un operatore o un'OPT
     * @throws DatiSchedaNonValidiException se il trimestre non è concluso, oppure se è precedente all'ultimo concluso,
     *         l'account non ne ha inviato la scheda e il Banco non tiene aperte le rettifiche
     */
    @Transactional(readOnly = true)
    public ModuloScheda modulo(IdentitaAutenticata attore, Trimestre scelto) {
        TipoScheda tipo = RegoleAccessoMonitoraggio.verificaCompilatore(attore);
        Instant adesso = orologio.instant();
        Trimestre trimestre = scelto == null ? calendario.ultimoConcluso() : calendario.concluso(scelto);
        Optional<Scheda> inviata = archivio.delTrimestre(attore.accountId(), trimestre);
        FinestraCorrezioni finestra = finestre.regole(tipo).finestra();
        if (inviata.isEmpty()) {
            verificaPrimoInvio(trimestre, finestra, adesso);
        }
        Anagrafica anagrafica = null;
        Inquadramento inquadramento = null;
        List<FiguraProfessionale> figure = List.of();
        if (tipo == TipoScheda.OPERATORE) {
            anagrafica = anagraficaDelProfilo(attore.accountId());
            inquadramento = inviata.or(() -> archivio.piuRecente(attore.accountId()))
                    .map(scheda -> scheda.dati().inquadramento())
                    .orElse(null);
            figure = catalogo.figure().perScheda(inviata.map(Scheda::dati).orElse(null));
        }
        return new ModuloScheda(tipo, trimestre, anagrafica, inquadramento, figure, inviata.orElse(null),
                DisponibilitaRettifica.di(finestra, adesso), calendario.ultimoConcluso(),
                archivio.trimestriPerAutore(attore.accountId()));
    }

    /**
     * Il primo invio vale per l'ultimo trimestre concluso. Un trimestre precedente rimasto senza scheda si recupera
     * solo mentre il Banco tiene aperte le rettifiche per quel tipo di scheda.
     */
    private void verificaPrimoInvio(Trimestre trimestre, FinestraCorrezioni finestra, Instant adesso) {
        if (finestra.stato(adesso) == FinestraCorrezioni.Stato.APERTA) {
            calendario.concluso(trimestre);
        } else {
            calendario.compilabile(trimestre);
        }
    }

    /**
     * Registra la scheda dell'ultimo trimestre concluso o, mentre il Banco tiene aperte le rettifiche, di un trimestre
     * precedente rimasto senza scheda. Le regole restano bloccate in lettura fino al salvataggio, come per una
     * rettifica: un recupero non entra dopo che il Banco ha chiuso. Due invii concorrenti dello stesso account per lo stesso trimestre
     * non registrano due schede: il secondo riceve un conflitto.
     *
     * @param attore identità verificata di un operatore o di un'OPT
     * @param trimestre trimestre rendicontato
     * @param ricevuti dati della scheda
     * @return la scheda registrata
     * @throws SecurityException se l'attore non è un operatore o un'OPT
     * @throws DatiSchedaNonValidiException se il trimestre non si può inviare o i dati non rispettano le regole
     * @throws ConflittoMonitoraggioException se all'operatore manca il codice fiscale
     * @throws it.unina.picus.monitoraggio.interno.dominio.SchedaGiaInviataException se il trimestre ha già una scheda
     */
    @Transactional
    public Scheda invia(IdentitaAutenticata attore, Trimestre trimestre, DatiRicevuti ricevuti) {
        TipoScheda tipo = RegoleAccessoMonitoraggio.verificaCompilatore(attore);
        Instant adesso = orologio.instant();
        if (trimestre.equals(calendario.ultimoConcluso())) {
            calendario.compilabile(trimestre);
        } else {
            verificaPrimoInvio(trimestre, finestre.bloccaPerRettifica(tipo), adesso);
        }
        DatiScheda dati = RegoleScheda.verifica(tipo, ricevuti, calendario.oggi(), figurePerScheda(tipo, null));
        Anagrafica anagrafica = tipo == TipoScheda.OPERATORE ? anagraficaCompleta(attore.accountId()) : null;
        Scheda scheda = new Scheda(new SchedaSintesi(UUID.randomUUID(), attore.accountId(), tipo, trimestre, adesso,
                VersioneScheda.PRIMO_INVIO), anagrafica, dati);
        archivio.registra(scheda);
        segnali.scheda(scheda.sintesi().id(), attore.accountId());
        if (tipo == TipoScheda.OPERATORE) {
            avviso.seCompleto(trimestre);
        }
        return scheda;
    }

    /**
     * Sostituisce i dati della scheda con quelli rettificati; l'anagrafica resta quella dell'invio. Scheda e regole
     * restano bloccate fino al commit: due rettifiche della stessa scheda si susseguono e un cambio di regole
     * concorrente vale per la rettifica che arriva dopo. Un rifiuto lascia la scheda com'era.
     *
     * @param attore identità verificata di chi ha inviato la scheda
     * @param schedaId scheda da rettificare
     * @param versioneAttesa versione della scheda da cui parte la rettifica
     * @param ricevuti dati rettificati, con le regole del primo invio
     * @return la scheda in vigore dopo la rettifica
     * @throws SecurityException se l'attore non ha inviato la scheda o la scheda non esiste
     * @throws ConflittoMonitoraggioException se la finestra è chiusa o scaduta, oppure se la scheda è stata
     *         rettificata dopo la lettura del client
     * @throws DatiSchedaNonValidiException se la versione manca o i dati non rispettano le regole
     */
    @Transactional
    public Scheda rettifica(IdentitaAutenticata attore, UUID schedaId, Integer versioneAttesa, DatiRicevuti ricevuti) {
        TipoScheda tipo = RegoleAccessoMonitoraggio.verificaCompilatore(attore);
        if (versioneAttesa == null) {
            throw new DatiSchedaNonValidiException(
                    Map.of("versione", "Indica la versione della scheda che stai rettificando."));
        }
        Optional<SchedaSintesi> bloccata = archivio.bloccaPerRettifica(schedaId);
        RegoleAccessoMonitoraggio.verificaRettifica(attore, bloccata.map(SchedaSintesi::autoreId).orElse(null));
        SchedaSintesi sintesi = bloccata.orElseThrow();
        Instant adesso = orologio.instant();
        finestre.bloccaPerRettifica(tipo).verifica(adesso, tipo);
        if (sintesi.versione().numero() != versioneAttesa) {
            throw new ConflittoMonitoraggioException(
                    "La scheda è stata rettificata dopo che l'hai aperta: riaprila per vedere i dati in vigore.");
        }
        List<FiguraProfessionale> ammesse = figurePerScheda(tipo, archivio.cerca(schedaId).orElseThrow());
        archivio.rettifica(schedaId, RegoleScheda.verifica(tipo, ricevuti, calendario.oggi(), ammesse), adesso);
        segnali.scheda(schedaId, sintesi.autoreId());
        return archivio.cerca(schedaId).orElseThrow();
    }

    /**
     * Le figure che un operatore può dichiarare, con l'elenco bloccato fino al commit: una figura scelta non sparisce
     * prima che la scheda sia salvata. Le OPT non dichiarano figure.
     */
    private List<FiguraProfessionale> figurePerScheda(TipoScheda tipo, Scheda inVigore) {
        return tipo == TipoScheda.OPERATORE
                ? catalogo.bloccaPerScheda().perScheda(inVigore == null ? null : inVigore.dati())
                : List.of();
    }

    private Anagrafica anagraficaDelProfilo(UUID operatoreId) {
        return anagrafiche.anagrafica(operatoreId)
                .map(registrata -> new Anagrafica(registrata.nome(), registrata.cognome(), registrata.codiceFiscale()))
                .orElseThrow(() -> new IllegalStateException("Operatore senza profilo"));
    }

    private Anagrafica anagraficaCompleta(UUID operatoreId) {
        Anagrafica anagrafica = anagraficaDelProfilo(operatoreId);
        if (anagrafica.codiceFiscale() == null || anagrafica.codiceFiscale().isBlank()) {
            throw new ConflittoMonitoraggioException(
                    "Il tuo profilo non ha il codice fiscale: chiedi al Banco di aggiungerlo, poi invia la scheda.");
        }
        return anagrafica;
    }
}
