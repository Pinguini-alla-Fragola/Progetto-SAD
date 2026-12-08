package it.unina.picus.richieste.interno.applicazione;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

import it.unina.picus.richieste.api.InvioRichiesteApi;
import it.unina.picus.richieste.api.OscuramentoNonDisponibileException;
import it.unina.picus.richieste.api.RichiestaNonRegistrataException;
import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.interno.dominio.DescrizioneOscurata;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.ValidazioneInvio;
import it.unina.picus.shared.Pagina;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Invio con la descrizione oscurata (#257): decora {@link ServizioInvioRichieste} e, prima di registrare la
 * richiesta, sostituisce i dati personali della descrizione con segnaposto come {@code [Persona 1]}. Le
 * consultazioni passano invariate.
 *
 * <p>Il riconoscimento avviene fuori dalla transazione di registrazione, così l'attesa del servizio non tiene
 * occupata una connessione al database. Se non è disponibile la richiesta non viene creata. La descrizione originale
 * resta in memoria solo durante l'invio: non viene salvata, registrata nei log né riportata negli errori; se ne salva
 * solo l'{@link ImpronteDescrizioni impronta}, che riconosce i ritenti.</p>
 *
 * <p>Se il Banco ha disattivato l'oscuramento ({@link ServizioPrivacyDescrizioni}), la descrizione si salva come
 * scritta dalla OPT, con la stessa impronta: un ritento resta riconosciuto anche se l'impostazione cambia tra due
 * tentativi. Se il Banco riattiva l'oscuramento prima che la descrizione in chiaro sia inserita, la registrazione si
 * annulla e la descrizione si oscura, sempre fuori dalla transazione, prima di registrarla di nuovo.</p>
 */
@Service
@Primary
class InvioConOscuramento implements InvioRichiesteApi {
    private static final Logger LOG = LoggerFactory.getLogger(InvioConOscuramento.class);

    private final ServizioInvioRichieste servizio;
    private final RiconoscimentoDatiPersonali riconoscimento;
    private final ImpronteDescrizioni impronte;
    private final ServizioPrivacyDescrizioni privacy;

    /**
     * Crea il decoratore.
     *
     * @param servizio invio e consultazione delle richieste
     * @param riconoscimento riconoscimento dei dati personali nella descrizione
     * @param impronte impronte delle descrizioni originali, per riconoscere i ritenti
     * @param privacy impostazione del Banco che attiva o disattiva l'oscuramento
     */
    InvioConOscuramento(ServizioInvioRichieste servizio, RiconoscimentoDatiPersonali riconoscimento,
            ImpronteDescrizioni impronte, ServizioPrivacyDescrizioni privacy) {
        this.servizio = servizio;
        this.riconoscimento = riconoscimento;
        this.impronte = impronte;
        this.privacy = privacy;
    }

    /**
     * {@inheritDoc}
     *
     * <p>Accesso e forma dei dati sono controllati prima del riconoscimento: un invio non ammesso non arriva mai al
     * servizio. La descrizione salvata è quella oscurata, o quella scritta se l'oscuramento è ancora disattivato al
     * momento dell'inserimento; un ritento si confronta con l'impronta dell'originale.</p>
     *
     * @throws RichiestaNonRegistrataException se la descrizione non può essere oscurata e il riferimento di invio non
     *                                         appartiene a una richiesta, che ora non potrà più registrare
     * @throws OscuramentoNonDisponibileException se la descrizione non può essere oscurata ma il riferimento è già
     *                                            associato a una richiesta registrata
     */
    @Override
    public RichiestaSintesi invia(IdentitaAutenticata attore, DatiInvio dati, UUID riferimentoInvio) {
        RegoleAccessoRichiesta.verificaOpt(attore);
        DatiInvio validati = ValidazioneInvio.normalizza(dati);
        String testo = validati.description();
        var impronta = impronte.di(attore.accountId(), riferimentoInvio, testo);
        if (testo != null && !privacy.oscuramentoAttivo()) {
            try {
                return servizio.registra(attore, validati, new DescrizioneScritta(testo, impronta, true),
                        riferimentoInvio);
            } catch (OscuramentoRiattivatoException e) {
                LOG.info("Oscuramento riattivato durante un invio: la descrizione viene oscurata prima di registrarla");
            }
        }
        return servizio.registra(attore, oscurati(attore, validati, riferimentoInvio),
                new DescrizioneScritta(testo, impronta, false), riferimentoInvio);
    }

    private DatiInvio oscurati(IdentitaAutenticata attore, DatiInvio dati, UUID riferimentoInvio) {
        if (dati.description() == null) {
            return dati;
        }
        try {
            return dati.conDescrizione(DescrizioneOscurata.componi(riconoscimento.scomponi(dati.description())));
        } catch (OscuramentoNonDisponibileException e) {
            throw servizio.rifiutaInvio(attore, riferimentoInvio) ? new RichiestaNonRegistrataException() : e;
        }
    }

    @Override
    public Pagina<RichiestaSintesi> elencoRichiesteOpt(IdentitaAutenticata attore, RicercaRichieste ricerca) {
        return servizio.elencoRichiesteOpt(attore, ricerca);
    }

    @Override
    public Pagina<RichiestaSintesi> codaBanco(IdentitaAutenticata attore, RicercaRichieste ricerca) {
        return servizio.codaBanco(attore, ricerca);
    }

    @Override
    public CodaBanco codaBancoConRiferimenti(IdentitaAutenticata attore, RicercaRichieste ricerca) {
        return servizio.codaBancoConRiferimenti(attore, ricerca);
    }

    @Override
    public long contaRichiesteNuove(IdentitaAutenticata attore) {
        return servizio.contaRichiesteNuove(attore);
    }

    @Override
    public void segnaCodaAperta(IdentitaAutenticata attore) {
        servizio.segnaCodaAperta(attore);
    }

    @Override
    public RichiestaDettaglio consultaRichiesta(IdentitaAutenticata attore, UUID richiestaId) {
        return servizio.consultaRichiesta(attore, richiestaId);
    }

    @Override
    public List<RichiestaDettaglio> consultaRichieste(IdentitaAutenticata attore, Collection<UUID> richiestaIds) {
        return servizio.consultaRichieste(attore, richiestaIds);
    }
}
