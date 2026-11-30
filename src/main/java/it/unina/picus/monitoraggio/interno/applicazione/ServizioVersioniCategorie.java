package it.unina.picus.monitoraggio.interno.applicazione;

import it.unina.picus.monitoraggio.api.GestioneCategorieApi;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioVersioniCategorie;
import it.unina.picus.monitoraggio.interno.dominio.ArchivioVersioniCategorie.Edizione;
import it.unina.picus.monitoraggio.interno.dominio.RegoleAccessoScheda;
import it.unina.picus.monitoraggio.interno.dominio.StatoVersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorieImmutabileException;
import it.unina.picus.monitoraggio.interno.dominio.VoceCategoriaVersione;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
@Profile("!skeleton")
@Transactional(readOnly = true)
class ServizioVersioniCategorie implements GestioneCategorieApi {
    private final ArchivioVersioniCategorie archivio;
    private final Clock clock;

    ServizioVersioniCategorie(ArchivioVersioniCategorie archivio, Clock clock) {
        this.archivio = archivio;
        this.clock = clock;
    }

    @Override
    public List<Versione> elenco(IdentitaAutenticata attore, String tracciato) {
        RegoleAccessoScheda.verificaRiepilogo(attore);
        return archivio.elencaVersioni(TracciatoMonitoraggio.daCodice(tracciato)).stream()
                .map(ServizioVersioniCategorie::proietta).toList();
    }

    @Override
    @Transactional
    public Versione crea(IdentitaAutenticata attore, String tracciato, Bozza bozza) {
        RegoleAccessoScheda.verificaRiepilogo(attore);
        var tipo = TracciatoMonitoraggio.daCodice(tracciato);
        var id = UUID.randomUUID();
        var versione = new VersioneCategorie(id, tipo, "v-" + id, StatoVersioneCategorie.BOZZA,
                etichetta(bozza), clock.instant().truncatedTo(ChronoUnit.MICROS), null, voci(bozza));
        archivio.creaBozza(versione);
        return proietta(new Edizione(versione, 0, List.of()));
    }

    @Override
    @Transactional
    public Versione aggiorna(IdentitaAutenticata attore, String tracciato, UUID id, Bozza bozza) {
        RegoleAccessoScheda.verificaRiepilogo(attore);
        var tipo = TracciatoMonitoraggio.daCodice(tracciato);
        var precedente = archivio.trovaVersione(tipo, id)
                .orElseThrow(() -> new NoSuchElementException("Versione di categorie non trovata")).versione();
        if (precedente.stato() != StatoVersioneCategorie.BOZZA) {
            throw new VersioneCategorieImmutabileException();
        }
        if (bozza == null || bozza.versioneRecord() == null || bozza.versioneRecord() < 0) {
            throw new IllegalArgumentException("Indica la revisione della bozza da aggiornare");
        }
        var versione = new VersioneCategorie(id, tipo, precedente.codiceVersione(), StatoVersioneCategorie.BOZZA,
                etichetta(bozza), precedente.creataIl(), null, voci(bozza));
        archivio.aggiornaBozza(versione, bozza.versioneRecord());
        return proietta(new Edizione(versione, bozza.versioneRecord() + 1, List.of()));
    }

    @Override
    @Transactional
    public Pubblicazione pubblica(IdentitaAutenticata attore, String tracciato, UUID id, Integer anno, Integer trimestre) {
        RegoleAccessoScheda.verificaRiepilogo(attore);
        var tipo = TracciatoMonitoraggio.daCodice(tracciato);
        if (anno == null || trimestre == null || anno > 9999) {
            throw new IllegalArgumentException("Indica anno e trimestre validi");
        }
        var periodo = new Trimestre(anno, trimestre);
        var data = clock.instant().truncatedTo(ChronoUnit.MICROS);
        archivio.pubblicaPerTrimestre(tipo, id, periodo, data);
        return new Pubblicazione(tipo.codice(), anno, trimestre, id, data);
    }

    private static String etichetta(Bozza bozza) {
        return testo(bozza == null ? null : bozza.etichetta(), 255, "Indica un'etichetta valida");
    }

    private static List<VoceCategoriaVersione> voci(Bozza bozza) {
        if (bozza.voci() == null || bozza.voci().isEmpty()) {
            throw new IllegalArgumentException("Indica almeno una categoria");
        }
        var definite = new ArrayList<VoceCategoriaVersione>();
        var codici = new HashSet<String>();
        for (Voce voce : bozza.voci()) {
            if (voce == null) {
                throw new IllegalArgumentException("Categoria non valida");
            }
            String nome = testo(voce.nome(), 255, "Indica un nome valido per la categoria");
            String descrizione = testo(voce.descrizione(), 1000, "Indica una descrizione valida per la categoria");
            String codice = voce.codice() == null ? codice(nome) : voce.codice().strip();
            if (!codici.add(codice)) {
                throw new IllegalArgumentException("Usa un codice distinto per ciascuna categoria");
            }
            definite.add(new VoceCategoriaVersione(codice, nome, descrizione, definite.size()));
        }
        return List.copyOf(definite);
    }

    private static String codice(String nome) {
        String codice = Normalizer.normalize(nome, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_").replaceAll("^_+|_+$", "");
        return codice.substring(0, Math.min(codice.length(), 64));
    }

    private static String testo(String valore, int limite, String errore) {
        if (valore == null || valore.isBlank() || valore.strip().length() > limite || valore.indexOf(0) >= 0) {
            throw new IllegalArgumentException(errore);
        }
        return valore.strip();
    }

    private static Versione proietta(Edizione edizione) {
        var v = edizione.versione();
        return new Versione(v.id(), v.descrizione(), v.codiceVersione(), v.stato().name(), edizione.revisione(),
                edizione.trimestri(), v.voci().stream().map(voce ->
                new Voce(voce.descrizione(), voce.definizione(), voce.codice())).toList());
    }
}
