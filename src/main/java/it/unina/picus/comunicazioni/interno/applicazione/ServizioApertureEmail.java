package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.interno.dominio.ArchivioAperture;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAperture.InvioRiuscito;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail.AvvisoPrenotato;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.GruppoAperture;
import it.unina.picus.comunicazioni.interno.dominio.MotivoAvvisoEmail;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAperture;
import it.unina.picus.utenze.api.ConsensiMisurazioneApi;
import it.unina.picus.utenze.api.ConsensoMisurazioneRevocato;
import it.unina.picus.utenze.api.RecapitiAccountApi;
import it.unina.picus.utenze.api.RecapitiAccountApi.Recapito;

/**
 * Misura le aperture degli avvisi email di comunicazioni e promemoria del Banco (#262), solo per chi ha dato il
 * consenso e solo con l'interruttore del Banco acceso.
 *
 * <p>Prima di ogni tentativo di spedizione {@link #prepara} ricontrolla interruttore e consenso e crea un codice nuovo,
 * legato all'invio: i tentativi tecnici e la ripetizione chiesta dal Banco restano lo stesso invio, ogni sollecito è un
 * invio nuovo. La preparazione blocca in condivisione l'interruttore e l'account destinatario fino al commit: uno
 * spegnimento o una revoca concorrenti aspettano e poi eliminano anche il codice appena nato. Appena prima di passare
 * il messaggio al server di posta, {@link #preparaPassaggio} ricontrolla interruttore, consenso e codice, rilegge il
 * recapito e segna l'istante del passaggio in una sola transazione breve, senza tenere blocchi durante la spedizione:
 * le richieste del codice contano solo da lì. Quando la spedizione riesce, {@link #riuscito} conta l'invio nel suo
 * gruppo, una volta sola, dall'istante del passaggio al server di posta; la prima richiesta del codice riuscito dentro
 * la finestra conta l'apertura.</p>
 *
 * <p>Gli account distinti di un gruppo si contano con chiavi temporanee, eliminate appena il gruppo raggiunge la
 * soglia. Nei log finiscono solo identificativi interni e numeri, mai i codici.</p>
 */
@Service
class ServizioApertureEmail implements ApertureEmail {

    private static final Logger LOG = LoggerFactory.getLogger(ServizioApertureEmail.class);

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
     * @return il codice da mettere nella parte HTML; vuoto se l'interruttore è spento, se il destinatario non ha un
     *         consenso valido, se l'avviso non è di quelli misurabili o se l'invio è già contato, per esempio quando
     *         riparte dopo un arresto
     */
    @Transactional
    public Optional<String> prepara(AvvisoPrenotato avviso) {
        if (!GENERI.contains(avviso.genere()) || !MOTIVI.contains(avviso.motivo())
                || archivio.invioGiaContato(avviso.invioId())
                || !archivio.misurazioneAttivaBloccata()
                || !consensi.misurazioneConsentita(avviso.destinatarioId())) {
            return Optional.empty();
        }
        String codice = RegoleAperture.nuovoCodice();
        archivio.preparaInvio(avviso.invioId(), avviso.destinatarioId(), avviso.genere(),
                RegoleAperture.impronta(codice), clock.instant());
        return Optional.of(codice);
    }

    /**
     * Prepara il passaggio al server di posta di un avviso misurato, in una transazione breve che finisce prima della
     * spedizione. Blocca in condivisione l'interruttore e l'account destinatario, poi rilegge consenso e recapito e, se
     * l'immagine resta, segna sul codice l'istante del passaggio, da cui contano le richieste. Uno spegnimento
     * concorrente aspetta la fine della preparazione; con l'interruttore acceso aspettano anche una revoca del consenso
     * o dell'account e un cambio di indirizzo, che altrimenti la precedono per intero: immagine e recapito vengono
     * sempre dallo stesso stato. L'istante si prende per ultimo, dopo le letture che possono aspettare.
     *
     * @param avviso avviso da spedire
     * @param codice codice preparato per il tentativo
     * @return il recapito da usare e, se l'immagine resta, l'istante del passaggio, da cui partono mese e finestra
     */
    @Transactional
    public Passaggio preparaPassaggio(AvvisoPrenotato avviso, String codice) {
        UUID destinatario = avviso.destinatarioId();
        boolean misurabile = archivio.misurazioneAttivaBloccata() && consensi.misurazioneConsentita(destinatario);
        Optional<Recapito> recapito = recapiti.recapitoAttivo(destinatario);
        Instant istante = clock.instant();
        boolean conImmagine = misurabile && recapito.isPresent()
                && archivio.segnaPassaggio(RegoleAperture.impronta(codice), istante);
        return new Passaggio(recapito, conImmagine ? Optional.of(istante) : Optional.empty());
    }

    /**
     * Conta l'invio riuscito di un avviso misurato. Un tentativo successivo dello stesso invio non lo conta di nuovo;
     * un invio eliminato da una revoca non si conta.
     *
     * @param avviso avviso appena spedito con l'immagine
     * @param codice codice del tentativo riuscito, l'unico che può contare l'apertura
     * @param inviatoIl istante in cui il messaggio è passato al server di posta: mese e finestra partono da qui
     */
    @Transactional
    public void riuscito(AvvisoPrenotato avviso, String codice, Instant inviatoIl) {
        LocalDate mese = RegoleAperture.meseDi(inviatoIl);
        archivio.segnaRiuscito(avviso.invioId(), RegoleAperture.impronta(codice), inviatoIl, mese,
                inviatoIl.plus(RegoleAperture.FINESTRA))
                .ifPresent(invio -> conta(invio, new GruppoAperture(mese, invio.genere())));
    }

    @Override
    @Transactional
    public void registraCaricamento(String codice) {
        if (!RegoleAperture.formaValida(codice)) {
            return;
        }
        archivio.registraCaricamento(RegoleAperture.impronta(codice), clock.instant())
                .ifPresent(archivio::contaApertura);
    }

    /**
     * Revoca del consenso, nella stessa transazione che la registra: i codici delle email già spedite all'account
     * smettono subito di valere e non tornano validi con un nuovo consenso. I conteggi restano.
     *
     * @param revoca account che ha revocato il consenso
     */
    @EventListener
    void consensoRevocato(ConsensoMisurazioneRevocato revoca) {
        int eliminati = archivio.eliminaInviiDi(revoca.accountId());
        if (eliminati > 0) {
            LOG.info("Misurazione delle aperture revocata: {} invii dell'account {} non più misurati", eliminati,
                    revoca.accountId());
        }
    }

    private void conta(InvioRiuscito invio, GruppoAperture gruppo) {
        boolean giaSufficiente = archivio.contaInvio(gruppo, invio.caricato());
        if (giaSufficiente) {
            return;
        }
        String chiave = RegoleAperture.chiaveDestinatario(gruppo, invio.destinatarioId());
        if (archivio.aggiungiDestinatario(gruppo, chiave) >= RegoleAperture.SOGLIA_DESTINATARI) {
            archivio.segnaSufficiente(gruppo);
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
