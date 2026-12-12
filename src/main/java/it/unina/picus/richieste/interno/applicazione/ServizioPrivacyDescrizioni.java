package it.unina.picus.richieste.interno.applicazione;

import java.time.Clock;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.richieste.api.ConflittoRichiestaException;
import it.unina.picus.richieste.interno.dominio.ImpostazioniPrivacy;
import it.unina.picus.richieste.interno.dominio.ImpostazioniPrivacyRepository;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Privacy delle descrizioni delle richieste (#257): il Banco attiva o disattiva l'oscuramento dei dati personali, e la
 * OPT sa prima di compilare il modulo se può scrivere una descrizione.
 *
 * <p>Con l'oscuramento attivo una descrizione si accetta solo se il servizio che la oscura risponde; spento, le
 * descrizioni nuove si salvano come le ha scritte la OPT. Le richieste già registrate non cambiano, mentre una
 * descrizione in chiaro non ancora inserita quando l'oscuramento torna attivo viene oscurata
 * ({@link ServizioInvioRichieste#registra}).</p>
 */
@Service
public class ServizioPrivacyDescrizioni {
    private static final Logger LOG = LoggerFactory.getLogger(ServizioPrivacyDescrizioni.class);

    private final ImpostazioniPrivacyRepository impostazioni;
    private final RiconoscimentoDatiPersonali riconoscimento;
    private final SegnaliRichieste segnali;
    private final Clock clock;

    ServizioPrivacyDescrizioni(ImpostazioniPrivacyRepository impostazioni, RiconoscimentoDatiPersonali riconoscimento,
            SegnaliRichieste segnali, Clock clock) {
        this.impostazioni = impostazioni;
        this.riconoscimento = riconoscimento;
        this.segnali = segnali;
        this.clock = clock;
    }

    /**
     * Stato della privacy delle descrizioni per il Banco.
     *
     * @param impostazioni impostazione corrente
     * @param servizioDisponibile {@code true} se il servizio di oscuramento risponde adesso
     */
    public record StatoPrivacy(ImpostazioniPrivacy impostazioni, boolean servizioDisponibile) {
    }

    /**
     * Legge l'impostazione e la disponibilità del servizio. Il controllo del servizio avviene fuori da ogni
     * transazione, per non tenere una connessione al database durante l'attesa.
     *
     * @param attore identità verificata
     * @return stato corrente
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è del Banco
     */
    public StatoPrivacy leggi(IdentitaAutenticata attore) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        return new StatoPrivacy(impostazioni.leggi(), riconoscimento.disponibile());
    }

    /**
     * Attiva o disattiva l'oscuramento delle descrizioni nuove, partendo dalla revisione letta.
     *
     * @param attore identità verificata
     * @param oscuramentoAttivo nuovo valore
     * @param versioneRecord revisione letta dal Banco
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è del Banco
     * @throws ConflittoRichiestaException se un altro utente ha cambiato l'impostazione dopo la lettura
     */
    @Transactional
    public void aggiorna(IdentitaAutenticata attore, boolean oscuramentoAttivo, long versioneRecord) {
        RegoleAccessoRichiesta.verificaBanco(attore);
        Instant istante = clock.instant();
        if (!impostazioni.aggiorna(oscuramentoAttivo, versioneRecord, attore.accountId(), istante)) {
            throw new ConflittoRichiestaException("Impostazione della privacy modificata da un altro utente");
        }
        segnali.impostazioni();
        LOG.info("Oscuramento delle descrizioni {} dall'account {}", oscuramentoAttivo ? "attivato" : "disattivato",
                attore.accountId());
    }

    /**
     * Dice alla OPT se può scrivere una descrizione: sì se l'oscuramento è spento o se il servizio risponde.
     *
     * @param attore identità verificata
     * @return {@code false} se l'oscuramento è attivo ma il servizio non è disponibile
     * @throws it.unina.picus.shared.AccessoNegatoException se l'attore non è una OPT
     */
    public boolean descrizioneCompilabile(IdentitaAutenticata attore) {
        RegoleAccessoRichiesta.verificaOpt(attore);
        return !oscuramentoAttivo() || riconoscimento.disponibile();
    }

    /** {@return {@code true} se le descrizioni nuove vanno oscurate} */
    boolean oscuramentoAttivo() {
        return impostazioni.leggi().oscuramentoAttivo();
    }
}
