package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import it.unina.picus.catalogo.api.CatalogoApi.Comune;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.NomiAccountApi.NomeERuolo;

/**
 * Nomi e indirizzi che gli strumenti aggiungono ai dati delle API: il nome del comune, il nome dell'organizzazione per
 * una OPT, lo pseudonimo per un operatore, la pagina di PICUS da aprire e gli orari a Roma. Il nome di una persona non
 * esce mai da qui.
 */
@Component
class Riferimenti {

    private static final String SENZA_NOME = "Account non disponibile";

    private final ConsultazioneCatalogoApi catalogo;
    private final NomiAccountApi nomi;
    private final Pseudonimi pseudonimi;
    private final String base;

    Riferimenti(ConsultazioneCatalogoApi catalogo, NomiAccountApi nomi, Pseudonimi pseudonimi,
            @Value("${picus.app.base-url}") String baseUrl) {
        this.catalogo = catalogo;
        this.nomi = nomi;
        this.pseudonimi = pseudonimi;
        String pulito = baseUrl.strip();
        this.base = pulito.endsWith("/") ? pulito.substring(0, pulito.length() - 1) : pulito;
    }

    /**
     * @param codici codici dei comuni
     * @return nome di ciascun comune trovato, per codice
     */
    Map<String, String> comuni(Collection<String> codici) {
        Map<String, String> nomiComuni = new HashMap<>();
        catalogo.cercaComuni(codici.stream().filter(Objects::nonNull).distinct().toList())
                .forEach((codice, comune) -> nomiComuni.put(codice, comune.nome()));
        return nomiComuni;
    }

    /**
     * @param codice codice del comune; {@code null} se non indicato
     * @return nome del comune, o il codice se non è più nel catalogo
     */
    String comune(String codice) {
        if (codice == null) {
            return null;
        }
        return catalogo.cercaComune(codice).map(Comune::nome).orElse(codice);
    }

    /**
     * Nome con cui gli account compaiono all'assistente: l'organizzazione per una OPT, lo pseudonimo per un operatore,
     * «Banco Alimentare» per il Banco. Lo pseudonimo dipende anche dall'account che legge: due account non possono
     * confrontare i propri pseudonimi per riconoscere lo stesso operatore.
     *
     * @param lettore account per cui l'assistente legge
     * @param accountIds account
     * @return nome da mostrare, per account
     */
    Map<UUID, String> account(UUID lettore, Collection<UUID> accountIds) {
        Map<UUID, String> nomiMostrati = new HashMap<>();
        accountConRuolo(lettore, accountIds).forEach((id, valore) -> nomiMostrati.put(id, valore.nome()));
        return nomiMostrati;
    }

    /** Un solo accesso alla rubrica per nomi mostrabili e ruoli, compresi gli account non più disponibili. */
    Map<UUID, Mostrato> accountConRuolo(UUID lettore, Collection<UUID> accountIds) {
        var ids = new HashSet<>(accountIds.stream().filter(Objects::nonNull).toList());
        Map<UUID, NomeERuolo> letti = nomi.nomiERuoli(ids);
        Map<UUID, Mostrato> mostrati = new HashMap<>();
        for (UUID id : ids) {
            var letto = letti.get(id);
            mostrati.put(id, new Mostrato(mostrato(lettore, id, letto), letto == null ? null : letto.ruolo().name()));
        }
        return mostrati;
    }

    record Mostrato(String nome, String ruolo) {}

    /**
     * @param percorso percorso della pagina, con la barra iniziale
     * @return indirizzo completo della pagina in PICUS
     */
    String pagina(String percorso) {
        return base + percorso;
    }

    /**
     * @param istante istante; {@code null} se assente
     * @return data e ora a Roma, con lo scarto da UTC
     */
    static OffsetDateTime roma(Instant istante) {
        return istante == null ? null : istante.atZone(OraDiRoma.FUSO).toOffsetDateTime();
    }

    /**
     * @param dal istante di partenza
     * @param adesso istante attuale
     * @return giorni interi trascorsi, mai negativi
     */
    static long giorni(Instant dal, Instant adesso) {
        return dal == null ? 0 : Math.max(0, Duration.between(dal, adesso).toDays());
    }

    private String mostrato(UUID lettore, UUID id, NomeERuolo letto) {
        if (letto == null) {
            return SENZA_NOME;
        }
        return switch (letto.ruolo()) {
            case OPERATORE -> pseudonimi.operatore(id, lettore);
            case BANCO -> "Banco Alimentare";
            case OPT -> letto.nome() == null || letto.nome().isBlank() ? SENZA_NOME : letto.nome();
        };
    }
}
