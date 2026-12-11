package it.unina.picus.monitoraggio.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.monitoraggio.interno.dominio.Anagrafica;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioSchede;
import it.unina.picus.monitoraggio.interno.dominio.ConflittoMonitoraggioException;
import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti;
import it.unina.picus.monitoraggio.interno.dominio.DatiScheda;
import it.unina.picus.monitoraggio.interno.dominio.DatiSchedaNonValidiException;
import it.unina.picus.monitoraggio.interno.dominio.FinestreRettifica;
import it.unina.picus.monitoraggio.interno.dominio.Inquadramento;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.RegoleScheda;
import it.unina.picus.monitoraggio.interno.dominio.Scheda;
import it.unina.picus.monitoraggio.interno.dominio.SchedaSintesi;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.VersioneScheda;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.api.AnagraficheOperatoriApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Compilazione della scheda trimestrale da parte di operatori e OPT: modulo, primo invio e rettifiche. Ogni account
 * invia una sola scheda per trimestre concluso; l'operatore la invia con l'anagrafica registrata dal Banco, che resta
 * quella dell'invio anche se il profilo cambia dopo.
 */
@Service
public class CompilazioneSchede {

    private final ArchivioSchede archivio;
    private final FinestreRettifica finestre;
    private final AnagraficheOperatoriApi anagrafiche;
    private final AvvisoSchedeComplete avviso;
    private final SegnaliMonitoraggio segnali;
    private final Clock orologio;

    CompilazioneSchede(ArchivioSchede archivio, FinestreRettifica finestre, AnagraficheOperatoriApi anagrafiche,
            AvvisoSchedeComplete avviso, SegnaliMonitoraggio segnali, Clock orologio) {
        this.archivio = archivio;
        this.finestre = finestre;
        this.anagrafiche = anagrafiche;
        this.avviso = avviso;
        this.segnali = segnali;
        this.orologio = orologio;
    }

    /**
     * @param attore identità verificata di un operatore o di un'OPT
     * @param scelto trimestre da compilare; {@code null} per l'ultimo concluso
     * @return modulo del trimestre, con la scheda già inviata se c'è
     * @throws SecurityException se l'attore non è un operatore o un'OPT
     * @throws DatiSchedaNonValidiException se il trimestre non è ancora concluso
     */
    @Transactional(readOnly = true)
    public ModuloScheda modulo(IdentitaAutenticata attore, Trimestre scelto) {
        TipoScheda tipo = RegoleAccessoMonitoraggio.verificaCompilatore(attore);
        Instant adesso = orologio.instant();
        LocalDate oggi = oggi(adesso);
        Trimestre trimestre = scelto == null ? Trimestre.ultimoConcluso(oggi) : scelto.verificaConcluso(oggi);
        Optional<Scheda> inviata = archivio.delTrimestre(attore.accountId(), trimestre);
        Anagrafica anagrafica = null;
        Inquadramento inquadramento = null;
        if (tipo == TipoScheda.OPERATORE) {
            anagrafica = anagraficaDelProfilo(attore.accountId());
            inquadramento = inviata.or(() -> archivio.piuRecente(attore.accountId()))
                    .map(scheda -> scheda.dati().inquadramento())
                    .orElse(null);
        }
        return new ModuloScheda(tipo, trimestre, anagrafica, inquadramento, inviata.orElse(null),
                DisponibilitaRettifica.di(finestre.regole(tipo).finestra(), adesso), Trimestre.primo(),
                Trimestre.ultimoConcluso(oggi));
    }

    /**
     * Registra la scheda di un trimestre concluso. Due invii concorrenti dello stesso account per lo stesso trimestre
     * non registrano due schede: il secondo riceve un conflitto.
     *
     * @param attore identità verificata di un operatore o di un'OPT
     * @param trimestre trimestre rendicontato
     * @param ricevuti dati della scheda
     * @return la scheda registrata
     * @throws SecurityException se l'attore non è un operatore o un'OPT
     * @throws DatiSchedaNonValidiException se il trimestre non è concluso o i dati non rispettano le regole
     * @throws ConflittoMonitoraggioException se all'operatore manca il codice fiscale
     * @throws it.unina.picus.monitoraggio.interno.dominio.SchedaGiaInviataException se il trimestre ha già una scheda
     */
    @Transactional
    public Scheda invia(IdentitaAutenticata attore, Trimestre trimestre, DatiRicevuti ricevuti) {
        TipoScheda tipo = RegoleAccessoMonitoraggio.verificaCompilatore(attore);
        Instant adesso = orologio.instant();
        LocalDate oggi = oggi(adesso);
        trimestre.verificaConcluso(oggi);
        DatiScheda dati = RegoleScheda.verifica(tipo, ricevuti, oggi);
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
        archivio.rettifica(schedaId, RegoleScheda.verifica(tipo, ricevuti, oggi(adesso)), adesso);
        segnali.scheda(schedaId, sintesi.autoreId());
        return archivio.cerca(schedaId).orElseThrow();
    }

    private static LocalDate oggi(Instant adesso) {
        return LocalDate.ofInstant(adesso, OraDiRoma.FUSO);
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
