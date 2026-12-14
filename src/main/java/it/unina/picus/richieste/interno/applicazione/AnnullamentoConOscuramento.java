package it.unina.picus.richieste.interno.applicazione;

import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.OscuramentoNonDisponibileException;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.DescrizioneOscurata;
import it.unina.picus.richieste.interno.dominio.MotivoAnnullamento;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Annullamento con il motivo oscurato: come per la descrizione di una richiesta ({@link InvioConOscuramento}), prima di
 * registrare il motivo i dati personali diventano segnaposto come {@code [Persona 1]}. È la porta d'ingresso dei
 * comandi HTTP di annullamento.
 *
 * <p>Il riconoscimento avviene fuori dalla transazione che blocca la pratica, così l'attesa del servizio non tiene
 * occupata una connessione al database né la pratica. Se il servizio non è disponibile la richiesta non si annulla;
 * un annullamento senza motivo, la ripetizione su una pratica già Annullata o una pratica cambiata dopo la lettura
 * non interroga il servizio. Il motivo
 * originale resta in memoria solo durante il comando: non viene salvato, registrato nei log né riportato negli
 * errori.</p>
 *
 * <p>Segue l'impostazione del Banco «Privacy dei dati» ({@link ServizioPrivacyDescrizioni}): disattivata, il motivo
 * si salva come scritto, senza email, telefoni, codici fiscali e IBAN. Se il Banco riattiva l'oscuramento prima che
 * il motivo in chiaro sia salvato, l'annullamento si ripete con il motivo oscurato.</p>
 */
@Service
public class AnnullamentoConOscuramento {
    private static final Logger LOG = LoggerFactory.getLogger(AnnullamentoConOscuramento.class);

    private final ServizioAnnullamentoRichieste annullamento;
    private final RiconoscimentoDatiPersonali riconoscimento;
    private final ServizioPrivacyDescrizioni privacy;

    /**
     * Crea il comando.
     *
     * @param annullamento registrazione dell'annullamento
     * @param riconoscimento riconoscimento dei dati personali nel motivo
     * @param privacy impostazione del Banco che attiva o disattiva l'oscuramento
     */
    AnnullamentoConOscuramento(ServizioAnnullamentoRichieste annullamento, RiconoscimentoDatiPersonali riconoscimento,
            ServizioPrivacyDescrizioni privacy) {
        this.annullamento = annullamento;
        this.riconoscimento = riconoscimento;
        this.privacy = privacy;
    }

    /**
     * Controlla l'accesso prima che il controller legga il corpo del comando.
     *
     * @param attore identità verificata dalla sessione
     * @param richiestaId identificativo della richiesta
     * @see ServizioAnnullamentoRichieste#verificaAccesso
     */
    public void verificaAccesso(IdentitaAutenticata attore, UUID richiestaId) {
        annullamento.verificaAccesso(attore, richiestaId);
    }

    /**
     * Annulla la richiesta come {@link ServizioAnnullamentoRichieste#annullaRichiesta(IdentitaAutenticata, UUID,
     * String, Set)}, con il motivo oscurato se l'oscuramento è attivo.
     *
     * @param attore identità verificata dalla sessione
     * @param richiestaId identificativo della richiesta
     * @param motivo motivo come l'ha scritto chi annulla, facoltativo da Creata
     * @param statiVisti stati in cui chi annulla ammette il comando, {@code null} se il client non pone precondizioni
     * @return sintesi della richiesta Annullata
     * @throws DatiRichiestaNonValidiException se il motivo manca dove è obbligatorio, è troppo lungo o non è testo
     *                                         semplice; con l'oscuramento disattivato anche se contiene identificativi
     * @throws OscuramentoNonDisponibileException se il motivo non può essere oscurato: la richiesta non è annullata
     * @throws ConflittoRichiestaException se la pratica è cambiata dopo la lettura, senza essere già Annullata: il
     *                                     motivo non viene oscurato
     */
    public RichiestaSintesi annullaRichiesta(IdentitaAutenticata attore, UUID richiestaId, String motivo,
            Set<StatoRichiesta> statiVisti) {
        var scritto = MotivoAnnullamento.scritto(motivo);
        if (scritto.vuoto() || !annullamento.registraIlMotivo(attore, richiestaId, statiVisti)) {
            return annullamento.annulla(attore, richiestaId, scritto, false, statiVisti);
        }
        if (!privacy.oscuramentoAttivo()) {
            try {
                return annullamento.annulla(attore, richiestaId, scritto, true, statiVisti);
            } catch (OscuramentoRiattivatoException e) {
                LOG.info("Oscuramento riattivato durante un annullamento: il motivo viene oscurato prima di "
                        + "registrarlo");
            }
        }
        var oscurato = MotivoAnnullamento.oscurato(motivo,
                testo -> DescrizioneOscurata.componi(riconoscimento.scomponi(testo)));
        return annullamento.annulla(attore, richiestaId, oscurato, false, statiVisti);
    }
}
