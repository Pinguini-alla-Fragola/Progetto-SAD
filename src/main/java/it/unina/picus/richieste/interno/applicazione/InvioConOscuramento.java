package it.unina.picus.richieste.interno.applicazione;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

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
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

/**
 * Invio con la descrizione oscurata (#257): decora {@link ServizioInvioRichieste} e, prima di registrare la
 * richiesta, sostituisce i dati personali della descrizione con segnaposto come {@code [Persona 1]}. Le
 * consultazioni passano invariate.
 *
 * <p>Il riconoscimento avviene fuori dalla transazione di registrazione, così l'attesa del servizio non tiene
 * occupata una connessione al database. Se non è disponibile la richiesta non viene creata. La descrizione originale
 * resta in memoria solo durante l'invio: non viene salvata, registrata nei log né riportata negli errori.</p>
 */
@Service
@Primary
class InvioConOscuramento implements InvioRichiesteApi {
    private final ServizioInvioRichieste servizio;
    private final RiconoscimentoDatiPersonali riconoscimento;

    /**
     * Crea il decoratore.
     *
     * @param servizio invio e consultazione delle richieste
     * @param riconoscimento riconoscimento dei dati personali nella descrizione
     */
    InvioConOscuramento(ServizioInvioRichieste servizio, RiconoscimentoDatiPersonali riconoscimento) {
        this.servizio = servizio;
        this.riconoscimento = riconoscimento;
    }

    /**
     * {@inheritDoc}
     *
     * <p>Accesso e forma dei dati sono controllati prima del riconoscimento: un invio non ammesso non arriva mai al
     * servizio. La descrizione salvata è quella oscurata.</p>
     *
     * @throws RichiestaNonRegistrataException se la descrizione non può essere oscurata e nessuna richiesta della OPT
     *                                         ha lo stesso riferimento di invio
     * @throws OscuramentoNonDisponibileException se la descrizione non può essere oscurata ma il riferimento è già
     *                                            associato a una richiesta registrata in un tentativo precedente
     */
    @Override
    public RichiestaSintesi invia(IdentitaAutenticata attore, DatiInvio dati, UUID riferimentoInvio) {
        RegoleAccessoRichiesta.verificaOpt(attore);
        DatiInvio validati = ValidazioneInvio.normalizza(dati);
        DatiInvio oscurati;
        try {
            oscurati = conDescrizioneOscurata(validati);
        } catch (OscuramentoNonDisponibileException e) {
            throw rifiuto(attore, riferimentoInvio, e);
        }
        return servizio.registra(attore, oscurati, riferimentoInvio);
    }

    /**
     * Il rifiuto è certo solo se il riferimento non appartiene già a una richiesta registrata: un ritento dopo una
     * risposta persa resta un errore generico, così il client conserva il riferimento e ritrova la richiesta.
     */
    private RuntimeException rifiuto(IdentitaAutenticata attore, UUID riferimentoInvio,
            OscuramentoNonDisponibileException e) {
        return servizio.invioRegistrato(attore, riferimentoInvio) ? e : new RichiestaNonRegistrataException();
    }

    private DatiInvio conDescrizioneOscurata(DatiInvio dati) {
        if (dati.description() == null) {
            return dati;
        }
        String oscurata = DescrizioneOscurata.componi(riconoscimento.scomponi(dati.description()));
        return new DatiInvio(dati.misuraId(), dati.tipoDestinatario(), dati.comuneCodice(), oscurata,
                dati.personeNucleo());
    }

    @Override
    public List<RichiestaSintesi> elencoRichiesteOpt(IdentitaAutenticata attore) {
        return servizio.elencoRichiesteOpt(attore);
    }

    @Override
    public List<RichiestaSintesi> codaBanco(IdentitaAutenticata attore) {
        return servizio.codaBanco(attore);
    }

    @Override
    public List<VoceCodaBanco> codaBancoConRiferimenti(IdentitaAutenticata attore) {
        return servizio.codaBancoConRiferimenti(attore);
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
