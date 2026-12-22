package it.unina.picus.utenze.interno.applicazione;

import java.util.List;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.interno.applicazione.AnteprimaImportazioneOpt.Confronto;
import it.unina.picus.utenze.interno.applicazione.AnteprimaImportazioneOpt.Valori;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.DatiOpt;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.Esito;
import it.unina.picus.utenze.interno.applicazione.ReportImportazioneOpt.RisultatoRiga;
import it.unina.picus.utenze.interno.dominio.ArchivioAnagraficaOpt;
import it.unina.picus.utenze.interno.dominio.ArchivioAnagraficaOpt.AnagraficaAttuale;

/** Applica una riga dell'importazione entro un confine transazionale indipendente. */
@Service
class ElaborazioneRigaOpt {

    private final ArchivioAnagraficaOpt archivio;
    private final RegistrazioneOptService registrazione;
    private final CodaInvitiImportazioneOpt codaInviti;
    private final InvioEmail invioEmail;

    ElaborazioneRigaOpt(ArchivioAnagraficaOpt archivio, RegistrazioneOptService registrazione,
                        CodaInvitiImportazioneOpt codaInviti, InvioEmail invioEmail) {
        this.archivio = archivio;
        this.registrazione = registrazione;
        this.codaInviti = codaInviti;
        this.invioEmail = invioEmail;
    }

    /**
     * Crea una OPT o aggiorna nome e comune di quella già registrata.
     *
     * @param autore account del Banco che conferma l'importazione
     * @param numeroRiga prima linea fisica della riga nel CSV
     * @param dati anagrafica convalidata
     * @param sedePrevista impronta della sede segnalata per la riga, nulla se mancava l'avviso
     * @return esito della riga, con l'indicazione dell'invito accodato per le nuove OPT
     * @throws DatiOptNonValidiException se l'anagrafica è in conflitto con i dati persistenti
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public RisultatoRiga applica(UUID autore, long numeroRiga, DatiOpt dati, String sedePrevista) {
        dati = registrazione.conComuneCanonico(dati);
        try {
            var accountId = archivio.cercaAccountPerCodiceStruttura(dati.codiceStruttura());
            if (accountId.isEmpty()) {
                codaInviti.accoda(registrazione.creaAccount(dati, autore));
                String messaggio = invioEmail.isSimulato()
                        ? "Invito di attivazione accodato in modalità simulata."
                        : "Invito di attivazione accodato. In caso di mancata ricezione, reinviarlo dalla gestione utenze.";
                return new RisultatoRiga(numeroRiga, Esito.CREATA, List.of(messaggio));
            }
            return aggiorna(numeroRiga, dati, accountId.orElseThrow(), sedePrevista);
        } catch (DataIntegrityViolationException ex) {
            throw ConflittiAnagraficaOpt.classifica(ex);
        }
    }

    /**
     * Dice quale esito avrebbe la riga se si importasse ora, senza scrivere nulla: è il controllo che il Banco vede
     * prima di confermare.
     *
     * @param numeroRiga prima linea fisica della riga nel CSV
     * @param dati anagrafica convalidata
     * @return esito previsto della riga
     * @throws DatiOptNonValidiException se l'anagrafica è in conflitto con i dati persistenti
     */
    @Transactional(readOnly = true)
    public Previsione prevedi(long numeroRiga, DatiOpt dati) {
        DatiOpt canonici = registrazione.conComuneCanonico(dati);
        var accountId = archivio.cercaAccountPerCodiceStruttura(canonici.codiceStruttura());
        if (accountId.isEmpty()) {
            registrazione.verificaDisponibili(canonici);
            return new Previsione(new RisultatoRiga(numeroRiga, Esito.CREATA, List.of()), null);
        }
        UUID id = accountId.orElseThrow();
        return confronta(numeroRiga, canonici, id, archivio.leggi(id).orElseThrow());
    }

    /** Rilegge lo stato corrente sotto lock prima di modificare l'anagrafica. */
    private RisultatoRiga aggiorna(long numeroRiga, DatiOpt dati, UUID accountId, String sedePrevista) {
        var attuale = archivio.bloccaPerAggiornare(accountId).orElseThrow();
        var previsione = confronta(numeroRiga, dati, accountId, attuale);
        if (previsione.sedeDaRimuovere() != null && !previsione.sedeDaRimuovere().equals(sedePrevista)) {
            return scartata(numeroRiga, "Il cambio di comune rimuoverebbe una sede non verificata. "
                    + "Ripeti il controllo del file prima di confermare la riga.").risultato();
        }
        RisultatoRiga esito = previsione.risultato();
        if (esito.esito() == Esito.AGGIORNATA) {
            archivio.salva(accountId, dati.nome(), dati.comuneCodice());
        }
        return esito;
    }

    /** Confronta la riga con la OPT registrata con lo stesso codice struttura. */
    private Previsione confronta(long numeroRiga, DatiOpt dati, UUID accountId, AnagraficaAttuale attuale) {
        if (attuale.revocato()) {
            return scartata(numeroRiga, "Utenza OPT revocata. Gestire la riga manualmente.");
        }

        boolean emailDiversa = !dati.email().equalsIgnoreCase(attuale.email());
        if (emailDiversa && archivio.emailOccupata(dati.email())) {
            return scartata(numeroRiga, "Esiste già un account associato a questa email.");
        }
        List<String> motivi = emailDiversa
                ? List.of("Email diversa da quella registrata. Gestire la modifica manualmente.")
                : List.of();
        boolean cambiaComune = !dati.comuneCodice().equals(attuale.comuneCodice());
        boolean aggiorna = cambiaComune || !dati.nome().equals(attuale.nome());
        var risultato = new RisultatoRiga(numeroRiga, aggiorna ? Esito.AGGIORNATA : Esito.INVARIATA, motivi);
        if (!aggiorna && !emailDiversa) {
            return new Previsione(risultato, null);
        }
        String sedeDaRimuovere = cambiaComune && attuale.sede() != null
                ? AvvisiSedeOpt.impronta(accountId, attuale, dati.comuneCodice()) : null;
        return new Previsione(risultato, new Confronto(dati.codiceStruttura(),
                new Valori(attuale.nome(), dati.nome()),
                new Valori(attuale.comuneCodice(), dati.comuneCodice()),
                emailDiversa ? new Valori(attuale.email(), dati.email()) : null,
                sedeDaRimuovere != null), sedeDaRimuovere);
    }

    private static Previsione scartata(long numeroRiga, String motivo) {
        return new Previsione(new RisultatoRiga(numeroRiga, Esito.SCARTATA, List.of(motivo)), null);
    }

    /** Alla conferma si restituisce solo il risultato, senza il confronto riservato all'anteprima. */
    record Previsione(RisultatoRiga risultato, Confronto confronto, String sedeDaRimuovere) {
        Previsione(RisultatoRiga risultato, Confronto confronto) {
            this(risultato, confronto, null);
        }
    }
}
