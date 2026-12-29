package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.agenti.interno.applicazione.StrumentoAssistente;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Dice all'assistente per quale ruolo lavora, quali permessi ha e che giorno è a Roma. Non restituisce il nome né
 * l'email dell'account.
 */
@Component
class StrumentoChiSono implements StrumentoAssistente {

    private static final Map<RuoloUtente, String> DESCRIZIONI = Map.of(
            RuoloUtente.BANCO, "Banco Alimentare: prende in carico le richieste di misure di accompagnamento, contatta "
                    + "chi può erogarle, conferma gli appuntamenti e gestisce comunicazioni e rendicontazione",
            RuoloUtente.OPT, "Organizzazione partner territoriale (OPT): invia le richieste di misure di "
                    + "accompagnamento e ne segue lo stato; può erogare misure rispondendo alle richieste di "
                    + "disponibilità; invia i conteggi trimestrali",
            RuoloUtente.OPERATORE, "Operatore del Banco, interno o esterno: risponde alle richieste di "
                    + "disponibilità, eroga le misure assegnate, segue i propri appuntamenti e invia la scheda "
                    + "trimestrale");

    private final Clock clock;

    StrumentoChiSono(Clock clock) {
        this.clock = clock;
    }

    @Override
    public String nome() {
        return "chi_sono";
    }

    @Override
    public String titolo() {
        return "Chi sono in PICUS";
    }

    @Override
    public String descrizione() {
        return "Restituisce il ruolo dell'account PICUS per cui lavori, i permessi che l'utente ti ha concesso e la "
                + "data di oggi a Roma. Chiamalo all'inizio per sapere quali domande hanno senso.";
    }

    @Override
    public Map<String, Object> schemaArgomenti() {
        return SchemaArgomenti.oggetto().mappa();
    }

    @Override
    public Ambito ambito() {
        return Ambito.LETTURA;
    }

    @Override
    public Set<RuoloUtente> ruoli() {
        return EnumSet.allOf(RuoloUtente.class);
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        RuoloUtente ruolo = chiamata.identita().ruolo();
        List<Permesso> permessi = Arrays.stream(Ambito.values()).filter(chiamata::concede)
                .map(ambito -> new Permesso(ambito.valore(), ambito.descrizione())).toList();
        return new Profilo(ruolo.name(), DESCRIZIONI.get(ruolo), permessi, chiamata.concede(Ambito.AZIONI),
                LocalDate.now(clock.withZone(OraDiRoma.FUSO)), OraDiRoma.FUSO.getId());
    }

    /**
     * @param ruolo ruolo dell'account
     * @param descrizioneRuolo cosa fa quel ruolo in PICUS
     * @param permessi permessi concessi all'assistente
     * @param azioniPreparabili se l'assistente può preparare azioni che l'utente conferma
     * @param oggi data di oggi a Roma
     * @param fusoOrario fuso delle date e degli orari di PICUS
     */
    record Profilo(String ruolo, String descrizioneRuolo, List<Permesso> permessi, boolean azioniPreparabili,
            LocalDate oggi, String fusoOrario) {
    }

    /**
     * @param ambito valore OAuth del permesso
     * @param descrizione cosa permette
     */
    record Permesso(String ambito, String descrizione) {
    }
}
