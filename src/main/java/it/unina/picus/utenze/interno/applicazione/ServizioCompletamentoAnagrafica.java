package it.unina.picus.utenze.interno.applicazione;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.shared.Errori;
import it.unina.picus.utenze.api.AnagraficaOperatoreApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.interno.dominio.CampoOperatore;
import it.unina.picus.utenze.interno.dominio.CatalogoLuoghiNascita;
import it.unina.picus.utenze.interno.dominio.DatiOperatore;
import it.unina.picus.utenze.interno.dominio.LuogoNascita;
import it.unina.picus.utenze.interno.dominio.RegistroOperatori;
import it.unina.picus.utenze.interno.dominio.RegistroOperatori.ProfiloAnagrafico;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;
import it.unina.picus.utenze.interno.dominio.RegolaAnagrafica;
import it.unina.picus.utenze.interno.dominio.RegolaCoerenzaAnagrafica;
import it.unina.picus.utenze.interno.dominio.ValidatoreDatiOperatore;

/**
 * Completa l'anagrafica di nascita dei profili storici e la espone alla scheda trimestrale. I profili esistenti non
 * vengono modificati né bloccati: restano senza data e luogo finché il Banco non li completa.
 */
@Service
@Transactional
class ServizioCompletamentoAnagrafica implements CompletamentoAnagraficaOperatori, AnagraficaOperatoreApi {

    private static final int RISULTATI_MASSIMI = 20;

    private final RegistroOperatori registro;
    private final CatalogoLuoghiNascita luoghi;
    private final ValidatoreDatiOperatore validatore;

    ServizioCompletamentoAnagrafica(RegistroOperatori registro, CatalogoLuoghiNascita luoghi) {
        this.registro = registro;
        this.luoghi = luoghi;
        this.validatore = new ValidatoreDatiOperatore(List.of(new RegolaAnagrafica(), new RegolaCoerenzaAnagrafica(luoghi)));
    }

    @Override
    public void completa(IdentitaAutenticata attore, UUID operatoreId, RichiestaAnagrafica richiesta) {
        RegoleAccessoUtenze.verificaBanco(attore);
        ProfiloAnagrafico profilo = profilo(operatoreId);
        if (profilo.codiceFiscale() == null) {
            throw new DatiOperatoreNonValidiException(Map.of(CampoOperatore.CODICE_FISCALE,
                    "Il profilo non ha un codice fiscale da verificare"));
        }
        DatiOperatore dati = new DatiOperatore(testo(richiesta.nome()), testo(richiesta.cognome()),
                profilo.codiceFiscale(), testo(richiesta.dataNascita()),
                maiuscolo(testo(richiesta.luogoNascitaCodice())), maiuscolo(testo(richiesta.sesso())), null, null,
                null, null, Set.of(), false);
        Errori errori = validatore.verifica(dati);
        if (!errori.vuoto()) {
            throw new DatiOperatoreNonValidiException(errori.perCampo());
        }
        registro.salvaNascita(operatoreId, dati.data(), dati.luogoNascitaCodice());
    }

    @Override
    @Transactional(readOnly = true)
    public List<LuogoNascita> cercaLuoghi(IdentitaAutenticata attore, String testo) {
        RegoleAccessoUtenze.verificaBanco(attore);
        return luoghi.cerca(testo, RISULTATI_MASSIMI);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AnagraficaOperatore> anagraficaPerScheda(IdentitaAutenticata attore, UUID operatoreId) {
        boolean banco = attore != null && attore.ruolo() == RuoloUtente.BANCO;
        boolean titolare = attore != null && attore.ruolo() == RuoloUtente.OPERATORE
                && operatoreId.equals(attore.accountId());
        ControlloAccesso.richiedi(banco || titolare, "Anagrafica riservata al Banco e all'Operatore stesso");
        ProfiloAnagrafico profilo = profilo(operatoreId);
        if (profilo.dataNascita() == null || profilo.luogoNascitaCodice() == null || profilo.codiceFiscale() == null) {
            return Optional.empty();
        }
        return luoghi.perCodice(profilo.luogoNascitaCodice()).map(luogo -> new AnagraficaOperatore(
                profilo.codiceFiscale(), profilo.dataNascita(), luogo.denominazione(), luogo.codice(),
                luogo.estero()));
    }

    private ProfiloAnagrafico profilo(UUID operatoreId) {
        return registro.profiloAnagrafico(operatoreId)
                .orElseThrow(() -> new UtenzaNonTrovataException("Operatore non trovato"));
    }

    private static String testo(String valore) {
        if (valore == null) {
            return null;
        }
        String ripulito = valore.strip();
        return ripulito.isEmpty() ? null : ripulito;
    }

    private static String maiuscolo(String valore) {
        return valore == null ? null : valore.toUpperCase(Locale.ROOT);
    }
}
