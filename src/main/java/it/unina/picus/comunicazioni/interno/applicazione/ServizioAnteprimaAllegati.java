package it.unina.picus.comunicazioni.interno.applicazione;

import java.util.UUID;

import org.springframework.stereotype.Service;

import it.unina.picus.comunicazioni.interno.dominio.AnteprimaPdf;
import it.unina.picus.comunicazioni.interno.dominio.FileSalvato;
import it.unina.picus.comunicazioni.interno.dominio.ImmaginePagina;
import it.unina.picus.comunicazioni.interno.dominio.PaginePdf;
import it.unina.picus.comunicazioni.interno.dominio.TipoAllegato;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Mostra le pagine di un allegato PDF con i permessi dello scaricamento. Prima del turno controlla solo il permesso. Dopo l’attesa lo ricontrolla nella transazione
 * di {@link ConsultazioneComunicazioni#scarica}, che si chiude prima del disegno: mentre si prepara una pagina nessuna
 * connessione al database resta occupata.
 */
@Service
class ServizioAnteprimaAllegati implements AnteprimaAllegati {

    private final ConsultazioneComunicazioni consultazione;
    private final AnteprimaPdf anteprima;

    ServizioAnteprimaAllegati(ConsultazioneComunicazioni consultazione, AnteprimaPdf anteprima) {
        this.consultazione = consultazione;
        this.anteprima = anteprima;
    }

    @Override
    public PaginePdf pagine(IdentitaAutenticata attore, UUID allegatoId) {
        consultazione.verificaAccessoAllegato(attore, allegatoId);
        return anteprima.pagine(() -> pdf(attore, allegatoId));
    }

    @Override
    public ImmaginePagina pagina(IdentitaAutenticata attore, UUID allegatoId, int numero) {
        consultazione.verificaAccessoAllegato(attore, allegatoId);
        return anteprima.pagina(() -> pdf(attore, allegatoId), numero)
                .orElseThrow(RisorsaComunicazioniNonTrovataException::new);
    }

    /** Un allegato che non è un PDF non ha pagine: per l'anteprima è come se non ci fosse. */
    private byte[] pdf(IdentitaAutenticata attore, UUID allegatoId) {
        FileSalvato file = consultazione.scarica(attore, allegatoId);
        if (file.tipo() != TipoAllegato.PDF) {
            throw new RisorsaComunicazioniNonTrovataException();
        }
        return file.contenuto();
    }
}
