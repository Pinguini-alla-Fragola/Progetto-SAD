package it.unina.picus.richieste.interno.applicazione;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import it.unina.picus.richieste.api.OscuramentoNonDisponibileException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi;
import it.unina.picus.richieste.interno.dominio.DescrizioneOscurata;
import it.unina.picus.richieste.interno.dominio.PreferenzeProposta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Proposte di appuntamento con le preferenze oscurate: decora {@link ServizioProposteAppuntamento} e, prima di
 * registrare una proposta, sostituisce i dati personali delle preferenze con segnaposto come {@code [Persona 1]},
 * come per la descrizione di una richiesta (#313) e il motivo di un annullamento. È l'unica implementazione di
 * {@link ProposteAppuntamentoApi}.
 *
 * <p>Accesso, stato della trattativa e forma dei campi si controllano prima del riconoscimento, che avviene fuori
 * dalla transazione: le preferenze di una proposta non ammessa non arrivano al servizio, e l'attesa non tiene
 * occupata una connessione al database. Senza preferenze il servizio non si chiama; se non è disponibile la proposta
 * non si registra.</p>
 *
 * <p>Se il Banco ha disattivato l'oscuramento ({@link ServizioPrivacyDescrizioni}), le preferenze si salvano come
 * scritte, senza identificativi delle persone assistite. Se il Banco lo riattiva prima del salvataggio, le preferenze
 * si oscurano e la proposta si registra di nuovo.</p>
 */
@Service
class ProposteConOscuramento implements ProposteAppuntamentoApi {
    private static final Logger LOG = LoggerFactory.getLogger(ProposteConOscuramento.class);

    private final ServizioProposteAppuntamento proposte;
    private final RiconoscimentoDatiPersonali riconoscimento;
    private final ServizioPrivacyDescrizioni privacy;

    /**
     * Crea il decoratore.
     *
     * @param proposte scambio delle proposte
     * @param riconoscimento riconoscimento dei dati personali nelle preferenze
     * @param privacy impostazione del Banco che attiva o disattiva l'oscuramento
     */
    ProposteConOscuramento(ServizioProposteAppuntamento proposte, RiconoscimentoDatiPersonali riconoscimento,
            ServizioPrivacyDescrizioni privacy) {
        this.proposte = proposte;
        this.riconoscimento = riconoscimento;
        this.privacy = privacy;
    }

    @Override
    public Trattativa consulta(IdentitaAutenticata attore, UUID richiestaId) {
        return proposte.consulta(attore, richiestaId);
    }

    /**
     * Trattativa di una pratica già letta, per la pagina della richiesta.
     *
     * @param attore Banco o erogatore assegnato
     * @param richiesta pratica letta
     * @return proposte e comandi che la parte dell'attore può eseguire
     * @throws SecurityException se l'attore non partecipa alla trattativa
     */
    Trattativa consulta(IdentitaAutenticata attore, RichiestaDiMisura richiesta) {
        return proposte.consulta(attore, richiesta);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Le preferenze salvate sono quelle oscurate, o quelle scritte se l'oscuramento è ancora disattivato al momento
     * del salvataggio.</p>
     *
     * @throws OscuramentoNonDisponibileException se le preferenze non possono essere oscurate: la proposta non si
     *                                            registra
     */
    @Override
    public Trattativa proponi(IdentitaAutenticata attore, UUID richiestaId, NuovaProposta proposta) {
        String testo = proposta == null ? null : proposta.preferenze();
        var scritte = PreferenzeProposta.scritte(testo);
        if (scritte.vuote()) {
            return proposte.proponi(attore, richiestaId, proposta, scritte, false);
        }
        proposte.verificaProposta(attore, richiestaId, proposta);
        if (!privacy.oscuramentoAttivo()) {
            try {
                return proposte.proponi(attore, richiestaId, proposta, scritte, true);
            } catch (OscuramentoRiattivatoException e) {
                LOG.info("Oscuramento riattivato durante una proposta: le preferenze vengono oscurate prima di "
                        + "registrarle");
            }
        }
        return proposte.proponi(attore, richiestaId, proposta, oscura(testo), false);
    }

    @Override
    public PropostaPronta prepara(IdentitaAutenticata attore, UUID richiestaId, NuovaProposta proposta) {
        String testo = proposta == null ? null : proposta.preferenze();
        var scritte = PreferenzeProposta.scritte(testo);
        if (scritte.vuote()) {
            return () -> proposte.proponi(attore, richiestaId, proposta, scritte, false);
        }
        proposte.verificaProposta(attore, richiestaId, proposta);
        if (!privacy.oscuramentoAttivo()) {
            return () -> registraScritte(attore, richiestaId, proposta, scritte);
        }
        var oscurate = oscura(testo);
        return () -> proposte.proponi(attore, richiestaId, proposta, oscurate, false);
    }

    /** Oscurare qui terrebbe aperta la transazione di chi registra: la proposta va preparata di nuovo. */
    private Trattativa registraScritte(IdentitaAutenticata attore, UUID richiestaId, NuovaProposta proposta,
            PreferenzeProposta scritte) {
        try {
            return proposte.proponi(attore, richiestaId, proposta, scritte, true);
        } catch (OscuramentoRiattivatoException e) {
            LOG.info("Oscuramento riattivato dopo la preparazione di una proposta: la proposta non si registra");
            throw new OscuramentoNonDisponibileException();
        }
    }

    private PreferenzeProposta oscura(String testo) {
        return PreferenzeProposta.oscurate(testo,
                scritto -> DescrizioneOscurata.componi(riconoscimento.scomponi(scritto)));
    }

    @Override
    public Trattativa assenti(IdentitaAutenticata attore, UUID richiestaId, int numero) {
        return proposte.assenti(attore, richiestaId, numero);
    }
}
