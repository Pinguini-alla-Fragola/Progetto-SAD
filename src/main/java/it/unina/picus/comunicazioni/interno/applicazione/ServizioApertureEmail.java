package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.interno.dominio.ArchivioAperture;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail.AvvisoPrenotato;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.MotivoAvvisoEmail;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAperture;
import it.unina.picus.utenze.api.ConsensiMisurazioneApi;
import it.unina.picus.utenze.api.RecapitiAccountApi;
import it.unina.picus.utenze.api.RecapitiAccountApi.Recapito;

/**
 * Misura le aperture complessive degli avvisi email di comunicazioni e promemoria del Banco (#262), con l'interruttore
 * del Banco acceso e per OPT e operatori che non si sono esclusi dal profilo.
 *
 * <p>Tutte le email di una campagna, cioè del primo invio di una comunicazione o di un suo sollecito, portano la stessa
 * immagine: PICUS conta quante email sono partite e quante volte l'immagine è stata caricata, senza sapere chi apre.
 * Il conteggio non deve poter descrivere poche persone: una campagna con meno di {@link RegoleAperture#SOGLIA_EMAIL}
 * destinatari misurabili alla sua prima preparazione non riceve un codice e i suoi avvisi partono senza immagine, anche
 * quando un avviso si ripete dopo che la pulizia ha eliminato la campagna: la decisione resta sulle voci di coda. I
 * caricamenti contano solo quando la campagna ha già almeno quella soglia di invii riusciti, così esclusioni ed errori
 * che riducono gli invii non lasciano conteggi di poche persone.</p>
 *
 * <p>Prima di ogni tentativo di spedizione {@link #prepara} ricontrolla interruttore ed esclusione e ritrova o registra
 * la campagna. La preparazione blocca in condivisione l'interruttore e l'account destinatario fino al commit: uno
 * spegnimento o un'esclusione concorrenti aspettano. Appena prima di passare il messaggio al server di posta,
 * {@link #preparaPassaggio} ricontrolla interruttore, esclusione e codice, rilegge il recapito e prende l'istante del
 * passaggio in una sola transazione breve, senza tenere blocchi durante la spedizione. Quando la spedizione riesce,
 * {@link #riuscito} conta l'email nella sua campagna, una volta sola, e solo allora l'istante del passaggio fissa mese
 * e finestra: un tentativo rifiutato non sposta nulla.</p>
 *
 * <p>Nei log finiscono solo identificativi interni e numeri, mai i codici.</p>
 */
@Service
class ServizioApertureEmail implements ApertureEmail {

    /** Avvisi che possono portare l'immagine: comunicazioni e promemoria del Banco, al primo invio e nei solleciti. */
    private static final Set<GenereComunicazione> GENERI = EnumSet.of(GenereComunicazione.COMUNICAZIONE,
            GenereComunicazione.PROMEMORIA);
    private static final Set<MotivoAvvisoEmail> MOTIVI = EnumSet.of(MotivoAvvisoEmail.INVIO,
            MotivoAvvisoEmail.SOLLECITO);

    private final ArchivioAperture archivio;
    private final ConsensiMisurazioneApi consensi;
    private final RecapitiAccountApi recapiti;
    private final Clock clock;

    ServizioApertureEmail(ArchivioAperture archivio, ConsensiMisurazioneApi consensi, RecapitiAccountApi recapiti,
            Clock clock) {
        this.archivio = archivio;
        this.consensi = consensi;
        this.recapiti = recapiti;
        this.clock = clock;
    }

    /**
     * Prepara il codice dell'immagine per un tentativo di spedizione, se l'avviso si può misurare.
     *
     * @param avviso avviso riservato per il tentativo
     * @return il codice della campagna da mettere nella parte HTML; vuoto se l'interruttore è spento, se il
     *         destinatario si è escluso o non è un'OPT o un operatore attivo, se l'avviso non è di quelli misurabili,
     *         se è già contato, per esempio quando riparte dopo un arresto, se la campagna è sotto soglia o se è
     *         chiusa, anche quando la pulizia l'ha già eliminata e l'avviso viene ripetuto
     */
    @Transactional
    public Optional<String> prepara(AvvisoPrenotato avviso) {
        if (!GENERI.contains(avviso.genere()) || !MOTIVI.contains(avviso.motivo())
                || archivio.invioGiaContato(avviso.invioId())
                || !archivio.misurazioneAttivaBloccata()
                || !consensi.misurazioneConsentita(avviso.destinatarioId())) {
            return Optional.empty();
        }
        UUID campagna = avviso.campagnaId();
        // Il segno sulla coda impedisce solo di registrare di nuovo: il codice si rilegge sempre per ultimo, così una
        // campagna eliminata dalla pulizia resta senza immagine e una appena registrata da un'altra consegna dà il suo.
        if (!archivio.campagnaRegistrata(campagna) && !archivio.campagnaGiaValutata(avviso.invioId())) {
            boolean sopraSoglia = consensi.quantiMisurabili(archivio.destinatariDellaCampagna(campagna))
                    >= RegoleAperture.SOGLIA_EMAIL;
            archivio.registraCampagna(campagna, avviso.genere(),
                    sopraSoglia ? Optional.of(RegoleAperture.nuovoCodice()) : Optional.empty(), clock.instant());
        }
        return archivio.codiceCampagna(campagna);
    }

    /**
     * Prepara il passaggio al server di posta di un avviso misurato, in una transazione breve che finisce prima della
     * spedizione. Blocca in condivisione l'interruttore e l'account destinatario, poi rilegge esclusione, recapito e
     * codice della campagna e, se l'immagine resta, prende l'istante del passaggio, che conterà solo se la spedizione
     * riesce. Uno spegnimento
     * concorrente aspetta la fine della preparazione; con l'interruttore acceso aspettano anche un'esclusione, una
     * revoca dell'account e un cambio di indirizzo, che altrimenti la precedono per intero: immagine e recapito vengono
     * sempre dallo stesso stato. L'istante si prende per ultimo, dopo le letture che possono aspettare.
     *
     * @param avviso avviso da spedire
     * @param codice codice della campagna preparato per il tentativo
     * @return il recapito da usare e, se l'immagine resta, l'istante del passaggio, da passare a {@link #riuscito}
     */
    @Transactional
    public Passaggio preparaPassaggio(AvvisoPrenotato avviso, String codice) {
        UUID destinatario = avviso.destinatarioId();
        boolean misurabile = archivio.misurazioneAttivaBloccata() && consensi.misurazioneConsentita(destinatario);
        Optional<Recapito> recapito = recapiti.recapitoAttivo(destinatario);
        Instant istante = clock.instant();
        boolean conImmagine = misurabile && recapito.isPresent() && archivio.codiceValido(avviso.campagnaId(), codice);
        return new Passaggio(recapito, conImmagine ? Optional.of(istante) : Optional.empty());
    }

    /**
     * Conta nella sua campagna l'invio riuscito di un avviso spedito con l'immagine: l'istante del passaggio fissa il
     * mese e l'inizio del conteggio se è il primo riuscito, e sposta la fine della finestra se la allunga. Un tentativo
     * successivo dello stesso avviso non lo conta di nuovo.
     *
     * @param avviso avviso appena spedito con l'immagine
     * @param istante istante del passaggio preparato da {@link #preparaPassaggio}
     */
    @Transactional
    public void riuscito(AvvisoPrenotato avviso, Instant istante) {
        archivio.contaInvio(avviso.invioId(), avviso.campagnaId(), istante, RegoleAperture.meseDi(istante),
                istante.plus(RegoleAperture.FINESTRA));
    }

    @Override
    @Transactional
    public void registraCaricamento(String codice) {
        if (RegoleAperture.formaValida(codice)) {
            archivio.contaCaricamento(codice, clock.instant(), RegoleAperture.SOGLIA_EMAIL);
        }
    }

    /**
     * Stato di un avviso misurato al passaggio al server di posta, letto in una sola transazione.
     *
     * @param recapito recapito dell'account destinatario, vuoto se non è più attivo
     * @param istante istante del passaggio se l'avviso parte con l'immagine, vuoto se parte senza
     */
    record Passaggio(Optional<Recapito> recapito, Optional<Instant> istante) {
    }
}
