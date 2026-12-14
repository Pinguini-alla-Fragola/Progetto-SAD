package it.unina.picus.utenze.interno.applicazione;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.interno.applicazione.ArchivioAnagraficaOperatori.AnagraficaOperatore;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.Esito;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.RisultatoRiga;
import it.unina.picus.utenze.interno.dominio.DatiOperatore;
import it.unina.picus.utenze.interno.dominio.RegistrazioneInConflittoException;
import it.unina.picus.utenze.interno.dominio.RegistroOperatori;
import it.unina.picus.utenze.interno.dominio.ValidatoreDatiOperatore;

/**
 * Una riga valida del CSV degli operatori, con le stesse regole del modulo «Nuovo operatore». Un operatore già
 * registrato, riconosciuto dal codice fiscale, non cambia: il Banco non modifica l'anagrafica di un operatore. Le sue
 * misure si confrontano per codice con tutte quelle associate, comprese le disattivate che l'esportazione riporta.
 */
@Service
class ElaborazioneRigaOperatore {

    static final String GIA_REGISTRATO = "Operatore già registrato con questo codice fiscale ma con dati diversi: "
            + "il file non li modifica.";
    static final String REVOCATO = "Operatore revocato con questo codice fiscale: riattivalo dal dettaglio dell'account.";

    private final ValidatoreDatiOperatore validatore;
    private final RegistroOperatori registro;
    private final ArchivioAnagraficaOperatori archivio;
    private final CodaInvitiImportazioneOpt codaInviti;
    private final InvioEmail invioEmail;
    private final RiferimentiCatalogo catalogo;

    ElaborazioneRigaOperatore(ValidatoreDatiOperatore validatore, RegistroOperatori registro,
            ArchivioAnagraficaOperatori archivio, CodaInvitiImportazioneOpt codaInviti, InvioEmail invioEmail,
            RiferimentiCatalogo catalogo) {
        this.validatore = validatore;
        this.registro = registro;
        this.archivio = archivio;
        this.codaInviti = codaInviti;
        this.invioEmail = invioEmail;
        this.catalogo = catalogo;
    }

    /**
     * Dice che cosa farebbe l'importazione con la riga, senza scrivere nulla.
     *
     * @param numeroRiga prima linea fisica della riga nel CSV
     * @param dati campi già tradotti e ripuliti
     * @param misure misure indicate dalla riga
     * @return esito previsto
     */
    @Transactional(readOnly = true)
    public RisultatoRiga prevedi(long numeroRiga, DatiOperatore dati, MisureRichieste misure) {
        return controlla(numeroRiga, dati, misure);
    }

    /**
     * Crea l'operatore in una transazione sua e mette in coda il link di attivazione, che parte dopo il commit.
     *
     * @param autore account del Banco che conferma l'importazione
     * @param numeroRiga prima linea fisica della riga nel CSV
     * @param dati campi già tradotti e ripuliti
     * @param misure misure indicate dalla riga
     * @return esito della riga
     * @throws RegistrazioneInConflittoException se un'altra creazione, nello stesso momento, ha salvato la stessa
     *         email o lo stesso codice fiscale: la transazione della riga si annulla
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public RisultatoRiga applica(UUID autore, long numeroRiga, DatiOperatore dati, MisureRichieste misure) {
        RisultatoRiga prevista = controlla(numeroRiga, dati, misure);
        if (prevista.esito() != Esito.CREATA) {
            return prevista;
        }
        codaInviti.accoda(registro.registra(dati, autore).id());
        return new RisultatoRiga(numeroRiga, Esito.CREATA, List.of(invioEmail.isSimulato()
                ? "Invito di attivazione accodato in modalità simulata."
                : "Invito di attivazione accodato. In caso di mancata ricezione, reinviarlo dalla gestione utenze."));
    }

    private RisultatoRiga controlla(long numeroRiga, DatiOperatore dati, MisureRichieste misure) {
        var registrato = dati.codiceFiscale() == null ? null
                : archivio.perCodiceFiscale(dati.codiceFiscale()).orElse(null);
        if (registrato != null) {
            return confronta(numeroRiga, dati, misure, registrato);
        }
        List<String> erroriMisure = misure.erroriPerNuovo();
        if (!erroriMisure.isEmpty()) {
            return scartata(numeroRiga, erroriMisure);
        }
        var errori = validatore.verifica(dati).perCampo();
        if (!errori.isEmpty()) {
            return scartata(numeroRiga, errori.entrySet().stream()
                    .map(errore -> TracciatoCsvOperatori.messaggio(errore.getKey(), errore.getValue())).toList());
        }
        return new RisultatoRiga(numeroRiga, Esito.CREATA, List.of());
    }

    private RisultatoRiga confronta(long numeroRiga, DatiOperatore dati, MisureRichieste misure,
            AnagraficaOperatore registrato) {
        if (registrato.revocato()) {
            return scartata(numeroRiga, List.of(REVOCATO));
        }
        var registrate = catalogo.codiciMisure(registrato.misure()).values();
        if (misure.uguali(registrate)) {
            // La lettura con le protezioni è quella dell'esportazione: coincide, quindi la cella non è ambigua.
            return uguali(dati, registrato) ? new RisultatoRiga(numeroRiga, Esito.INVARIATA, List.of())
                    : scartata(numeroRiga, List.of(GIA_REGISTRATO));
        }
        List<String> ambiguita = misure.erroriPerRegistrato(registrate);
        return scartata(numeroRiga, ambiguita.isEmpty() ? List.of(GIA_REGISTRATO) : ambiguita);
    }

    /** Confronta i campi che il Banco inserisce alla creazione, misure escluse, già nella forma in cui si salvano. */
    private static boolean uguali(DatiOperatore dati, AnagraficaOperatore registrato) {
        return List.of(nullo(dati.nome()), nullo(dati.cognome()), nullo(dati.email()), nullo(dati.telefono()),
                        nullo(dati.comuneCodice()), nullo(dati.tipologia()))
                .equals(List.of(nullo(registrato.nome()), nullo(registrato.cognome()), nullo(registrato.email()),
                        nullo(registrato.telefono()), nullo(registrato.comuneCodice()),
                        registrato.tipologia().name()))
                && dati.centroPicus() == registrato.centroPicus();
    }

    private static String nullo(String valore) {
        return valore == null ? "" : valore;
    }

    static RisultatoRiga scartata(long numeroRiga, List<String> motivi) {
        return new RisultatoRiga(numeroRiga, Esito.SCARTATA, motivi);
    }
}
