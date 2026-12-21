package it.unina.picus.rendicontazione.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.rendicontazione.dominio.Anagrafica;
import it.unina.picus.rendicontazione.dominio.AnagraficheOperatori;
import it.unina.picus.rendicontazione.dominio.ArchivioSchede;
import it.unina.picus.rendicontazione.dominio.CatalogoFigure;
import it.unina.picus.rendicontazione.dominio.ConflittoMonitoraggioException;
import it.unina.picus.rendicontazione.dominio.DatiRicevuti;
import it.unina.picus.rendicontazione.dominio.DatiScheda;
import it.unina.picus.rendicontazione.dominio.DatiSchedaNonValidiException;
import it.unina.picus.rendicontazione.dominio.FiguraProfessionale;
import it.unina.picus.rendicontazione.dominio.FigureProfessionali;
import it.unina.picus.rendicontazione.dominio.FinestraCorrezioni;
import it.unina.picus.rendicontazione.dominio.FinestreRettifica;
import it.unina.picus.rendicontazione.dominio.Inquadramento;
import it.unina.picus.rendicontazione.dominio.RegoleAccessoMonitoraggio;
import it.unina.picus.rendicontazione.dominio.RegoleScheda;
import it.unina.picus.rendicontazione.dominio.Scheda;
import it.unina.picus.rendicontazione.dominio.SchedaCambiataException;
import it.unina.picus.rendicontazione.dominio.SchedaGiaInviataException;
import it.unina.picus.rendicontazione.dominio.SchedaSintesi;
import it.unina.picus.rendicontazione.dominio.TipoScheda;
import it.unina.picus.rendicontazione.dominio.Trimestre;
import it.unina.picus.rendicontazione.dominio.UtenzeNonDisponibiliException;
import it.unina.picus.rendicontazione.dominio.VersioneScheda;
import it.unina.picus.rendicontazione.comune.IdentitaAutenticata;

/**
 * Compilazione della scheda trimestrale da parte di operatori e OPT: modulo, primo invio e rettifiche. Ogni account
 * invia una sola scheda per trimestre. Il primo invio vale per l'ultimo trimestre concluso; uno precedente rimasto
 * senza scheda si recupera solo mentre il Banco tiene aperte le rettifiche, che servono anche a correggere quelli già
 * inviati. L'operatore invia con l'anagrafica registrata dal Banco, che resta quella dell'invio anche se il profilo
 * cambia dopo: il servizio la chiede a Utenze al momento della richiesta. Una richiesta ripetuta, per esempio dopo un
 * timeout, non registra due volte: il secondo invio riceve un conflitto con la scheda registrata e una rettifica
 * ripetuta con gli stessi dati riceve la scheda in vigore. Le figure professionali si scelgono fra quelle attive
 * nell'elenco del Banco; una rettifica tiene anche quelle che la scheda dichiarava, se nel frattempo il Banco le ha
 * disattivate.
 */
@Service
public class CompilazioneSchede {

    private final ArchivioSchede archivio;
    private final CatalogoFigure catalogo;
    private final FinestreRettifica finestre;
    private final AnagraficheOperatori anagrafiche;
    private final VerificaCompletezza completezza;
    private final EventiRendicontazione eventi;
    private final CalendarioMonitoraggio calendario;
    private final Clock orologio;
    private final TransactionTemplate lettura;
    private final TransactionTemplate scrittura;

    CompilazioneSchede(ArchivioSchede archivio, CatalogoFigure catalogo, FinestreRettifica finestre,
            AnagraficheOperatori anagrafiche, VerificaCompletezza completezza, EventiRendicontazione eventi,
            CalendarioMonitoraggio calendario, Clock orologio, PlatformTransactionManager transazioni) {
        this.archivio = archivio;
        this.catalogo = catalogo;
        this.finestre = finestre;
        this.anagrafiche = anagrafiche;
        this.completezza = completezza;
        this.eventi = eventi;
        this.calendario = calendario;
        this.orologio = orologio;
        this.lettura = new TransactionTemplate(transazioni);
        this.lettura.setReadOnly(true);
        this.scrittura = new TransactionTemplate(transazioni);
    }

    /**
     * Le letture del database stanno in una transazione che si chiude prima di chiedere l'anagrafica a Utenze: una
     * risposta lenta non tiene occupata una connessione.
     *
     * @param attore identità verificata di un operatore o di un'OPT
     * @param scelto trimestre da compilare o da riaprire; {@code null} per l'ultimo concluso
     * @return modulo del trimestre, con la scheda già inviata se c'è; senza anagrafica se Utenze non risponde
     * @throws SecurityException se l'attore non è un operatore o un'OPT
     * @throws DatiSchedaNonValidiException se il trimestre non è concluso, oppure se è precedente all'ultimo concluso,
     *         l'account non ne ha inviato la scheda e il Banco non tiene aperte le rettifiche
     */
    public ModuloScheda modulo(IdentitaAutenticata attore, Trimestre scelto) {
        TipoScheda tipo = RegoleAccessoMonitoraggio.verificaCompilatore(attore);
        ModuloScheda senzaAnagrafica = lettura.execute(stato -> moduloSenzaAnagrafica(tipo, attore, scelto));
        if (tipo != TipoScheda.OPERATORE) {
            return senzaAnagrafica;
        }
        try {
            return senzaAnagrafica.conAnagrafica(anagraficaDelProfilo(attore.accountId()));
        } catch (UtenzeNonDisponibiliException ex) {
            return senzaAnagrafica.conAnagrafica(null);
        }
    }

    private ModuloScheda moduloSenzaAnagrafica(TipoScheda tipo, IdentitaAutenticata attore, Trimestre scelto) {
        Instant adesso = orologio.instant();
        Trimestre trimestre = scelto == null ? calendario.ultimoConcluso() : calendario.concluso(scelto);
        Optional<Scheda> inviata = archivio.delTrimestre(attore.accountId(), trimestre);
        FinestraCorrezioni finestra = finestre.regole(tipo).finestra();
        if (inviata.isEmpty()) {
            verificaPrimoInvio(trimestre, finestra, adesso);
        }
        Inquadramento inquadramento = null;
        List<FiguraProfessionale> figure = List.of();
        if (tipo == TipoScheda.OPERATORE) {
            inquadramento = inviata.or(() -> archivio.piuRecente(attore.accountId()))
                    .map(scheda -> scheda.dati().inquadramento())
                    .orElse(null);
            figure = catalogo.figure().perScheda(inviata.map(Scheda::dati).orElse(null));
        }
        return new ModuloScheda(tipo, trimestre, null, true, inquadramento, figure, inviata.orElse(null),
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
     * rettifica: un recupero non entra dopo che il Banco ha chiuso. Due invii concorrenti dello stesso account per lo
     * stesso trimestre non registrano due schede: il secondo riceve un conflitto.
     *
     * <p>Le due chiamate a Utenze, per l'anagrafica e per la completezza, avvengono fuori dalle transazioni: Utenze
     * lenta non trattiene connessioni né blocchi. I controlli si fanno prima di chiedere l'anagrafica, perché un invio
     * non valido o ripetuto abbia subito la sua risposta, e di nuovo nella transazione che registra la scheda.</p>
     *
     * @param attore identità verificata di un operatore o di un'OPT
     * @param trimestre trimestre rendicontato
     * @param ricevuti dati della scheda
     * @return la scheda registrata
     * @throws SecurityException se l'attore non è un operatore o un'OPT
     * @throws DatiSchedaNonValidiException se il trimestre non si può inviare o i dati non rispettano le regole
     * @throws ConflittoMonitoraggioException se all'operatore manca il codice fiscale
     * @throws SchedaGiaInviataException se il trimestre ha già una scheda
     * @throws UtenzeNonDisponibiliException se Utenze non dà l'anagrafica dell'operatore
     */
    public Scheda invia(IdentitaAutenticata attore, Trimestre trimestre, DatiRicevuti ricevuti) {
        TipoScheda tipo = RegoleAccessoMonitoraggio.verificaCompilatore(attore);
        if (tipo != TipoScheda.OPERATORE) {
            return scrittura.execute(stato -> registra(tipo, attore.accountId(), trimestre, ricevuti, null));
        }
        lettura.executeWithoutResult(stato -> datiDelPrimoInvio(tipo, attore.accountId(), trimestre, ricevuti,
                () -> finestre.regole(tipo).finestra(), catalogo::figure, orologio.instant()));
        Anagrafica anagrafica = anagraficaCompleta(attore.accountId());
        Scheda scheda = scrittura.execute(stato -> {
            Scheda registrata = registra(tipo, attore.accountId(), trimestre, ricevuti, anagrafica);
            completezza.segna(List.of(trimestre));
            return registrata;
        });
        completezza.verificaSegnati(List.of(trimestre));
        return scheda;
    }

    private Scheda registra(TipoScheda tipo, UUID autore, Trimestre trimestre, DatiRicevuti ricevuti,
            Anagrafica anagrafica) {
        Instant adesso = orologio.instant();
        DatiScheda dati = datiDelPrimoInvio(tipo, autore, trimestre, ricevuti,
                () -> finestre.bloccaPerRettifica(tipo), catalogo::bloccaPerScheda, adesso);
        Scheda scheda = new Scheda(new SchedaSintesi(UUID.randomUUID(), autore, tipo, trimestre, adesso,
                VersioneScheda.PRIMO_INVIO), anagrafica, dati);
        archivio.registra(scheda);
        eventi.schedaInviata(scheda.sintesi());
        return scheda;
    }

    /** Controlla che il trimestre si possa inviare, che i dati siano validi e che la scheda non ci sia già. */
    private DatiScheda datiDelPrimoInvio(TipoScheda tipo, UUID autore, Trimestre trimestre, DatiRicevuti ricevuti,
            Supplier<FinestraCorrezioni> finestra, Supplier<FigureProfessionali> elenco, Instant adesso) {
        if (trimestre.equals(calendario.ultimoConcluso())) {
            calendario.compilabile(trimestre);
        } else {
            verificaPrimoInvio(trimestre, finestra.get(), adesso);
        }
        DatiScheda dati = RegoleScheda.verifica(tipo, ricevuti, calendario.oggi(),
                tipo == TipoScheda.OPERATORE ? elenco.get().perScheda(null) : List.of());
        if (archivio.delTrimestre(autore, trimestre).isPresent()) {
            throw new SchedaGiaInviataException(autore, trimestre);
        }
        return dati;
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
     * @throws ConflittoMonitoraggioException se la finestra è chiusa o scaduta
     * @throws SchedaCambiataException se la scheda è stata rettificata dopo la lettura del client e i dati ricevuti
     *         non sono quelli in vigore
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
        Scheda inVigore = archivio.cerca(schedaId).orElseThrow();
        List<FiguraProfessionale> ammesse = figurePerRettifica(tipo, inVigore);
        if (sintesi.versione().numero() == versioneAttesa + 1) {
            Optional<Scheda> ripetuta = giaInVigore(tipo, inVigore, ricevuti, ammesse);
            if (ripetuta.isPresent()) {
                return ripetuta.get();
            }
        }
        Instant adesso = orologio.instant();
        finestre.bloccaPerRettifica(tipo).verifica(adesso, tipo);
        if (sintesi.versione().numero() != versioneAttesa) {
            throw new SchedaCambiataException(schedaId);
        }
        archivio.rettifica(schedaId, RegoleScheda.verifica(tipo, ricevuti, calendario.oggi(), ammesse), adesso);
        Scheda rettificata = archivio.cerca(schedaId).orElseThrow();
        eventi.schedaRettificata(rettificata.sintesi());
        return rettificata;
    }

    /**
     * La stessa rettifica ripetuta, per esempio dopo un timeout, trova i propri dati già in vigore. Dati non validi
     * non sono una ripetizione: seguono il percorso di ogni rettifica, con i suoi errori.
     */
    private Optional<Scheda> giaInVigore(TipoScheda tipo, Scheda inVigore, DatiRicevuti ricevuti,
            List<FiguraProfessionale> ammesse) {
        try {
            DatiScheda dati = RegoleScheda.verifica(tipo, ricevuti, calendario.oggi(), ammesse);
            return dati.stessiValori(inVigore.dati()) ? Optional.of(inVigore) : Optional.empty();
        } catch (DatiSchedaNonValidiException ex) {
            return Optional.empty();
        }
    }

    /**
     * Le figure che un operatore può dichiarare in una rettifica, con l'elenco bloccato fino al commit: una figura
     * scelta non sparisce prima che la scheda sia salvata. Le OPT non dichiarano figure.
     */
    private List<FiguraProfessionale> figurePerRettifica(TipoScheda tipo, Scheda inVigore) {
        return tipo == TipoScheda.OPERATORE ? catalogo.bloccaPerScheda().perScheda(inVigore.dati()) : List.of();
    }

    private Anagrafica anagraficaDelProfilo(UUID operatoreId) {
        return anagrafiche.anagrafica(operatoreId)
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
