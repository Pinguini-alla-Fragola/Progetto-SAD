package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.ErogatoreCandidato;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Fatti della ricerca dell'erogatore su cui gli stati decidono interpello, assegnazione e rifiuto: lo storico dei
 * contatti della pratica e le opzioni compatibili. Non legge nulla da sé: chi la costruisce le ha già lette sotto il
 * lock della pratica. Le opzioni compatibili interrogano il Catalogo, quindi si leggono una volta e solo se servono;
 * quelle degli erogatori a cui il Banco ha ritirato un contatto non contano più.
 */
public final class RicercaPratica {
    private final Supplier<List<ContattoDisponibilita>> leggiStorico;
    private final Supplier<List<ErogatoreCandidato>> leggiCompatibili;
    private List<ContattoDisponibilita> storico;
    private Map<Opzione, ContattoDisponibilita> ultimi;
    private List<ErogatoreCandidato> compatibili;

    private RicercaPratica(Supplier<List<ContattoDisponibilita>> storico,
            Supplier<List<ErogatoreCandidato>> compatibili) {
        this.leggiStorico = Objects.requireNonNull(storico, "storico");
        this.leggiCompatibili = Objects.requireNonNull(compatibili, "compatibili");
    }

    /**
     * Ricerca della pratica con lo storico dei contatti già letto.
     *
     * @param storico contatti della pratica in ordine di invio
     * @param compatibili opzioni compatibili con la pratica, lette solo alla prima richiesta: la ricerca esclude da sé
     *                    gli erogatori ritirati
     * @return fatti della ricerca
     */
    public static RicercaPratica di(List<ContattoDisponibilita> storico,
            Supplier<List<ErogatoreCandidato>> compatibili) {
        var copia = List.copyOf(storico);
        return new RicercaPratica(() -> copia, compatibili);
    }

    /**
     * Ricerca della pratica che legge storico e opzioni solo se uno stato ne ha bisogno: un comando che lo stato non
     * ammette non legge nulla.
     *
     * @param storico contatti della pratica in ordine di invio
     * @param compatibili opzioni compatibili con la pratica; la ricerca esclude da sé gli erogatori ritirati
     * @return fatti della ricerca
     */
    public static RicercaPratica daLeggere(Supplier<List<ContattoDisponibilita>> storico,
            Supplier<List<ErogatoreCandidato>> compatibili) {
        return new RicercaPratica(storico, compatibili);
    }

    /** {@return se un erogatore interpellato non ha ancora risposto} */
    public boolean contattoInAttesa() {
        return storico().stream().anyMatch(c -> c.esito() == EsitoContatto.IN_ATTESA);
    }

    /** {@return se il Banco ha ritirato un contatto con questo erogatore: non lo si interpella né assegna più} */
    public boolean ritirato(UUID erogatoreId) {
        return storico().stream()
                .anyMatch(c -> c.esito() == EsitoContatto.RITIRATO && c.erogatoreId().equals(erogatoreId));
    }

    /**
     * Contatto più recente per un'opzione.
     *
     * @param erogatoreId erogatore dell'opzione
     * @param ambito ambito dell'opzione
     * @return ultimo contatto, vuoto se l'opzione non è mai stata interpellata
     */
    public Optional<ContattoDisponibilita> ultimoPer(UUID erogatoreId, AmbitoContatto ambito) {
        if (ultimi == null) {
            Map<Opzione, ContattoDisponibilita> perOpzione = new HashMap<>();
            // Lo storico è in ordine di invio: per ogni opzione resta il contatto più recente.
            storico().forEach(c -> perOpzione.put(new Opzione(c.erogatoreId(), c.ambito()), c));
            ultimi = Map.copyOf(perOpzione);
        }
        return Optional.ofNullable(ultimi.get(new Opzione(erogatoreId, ambito)));
    }

    /** {@return se l'opzione è tra quelle compatibili con la pratica} */
    public boolean compatibile(UUID erogatoreId, AmbitoContatto ambito) {
        return compatibili().stream().anyMatch(o -> o.accountId().equals(erogatoreId) && o.ambito() == ambito);
    }

    /** {@return se ogni opzione compatibile, compresa quella a distanza, ha come ultimo esito un diniego} */
    public boolean opzioniEsaurite() {
        return !haOpzioniNonDeclinate(compatibili());
    }

    /** {@return se ogni opzione compatibile locale, cioè non a distanza, ha come ultimo esito un diniego} */
    public boolean localiEsauriti() {
        return !haOpzioniNonDeclinate(compatibili().stream()
                .filter(o -> o.ambito() != AmbitoContatto.CENTRO_PICUS_A_DISTANZA).toList());
    }

    /**
     * Perché il rifiuto non è ancora possibile durante la ricerca: prima il contatto in attesa, poi le opzioni da
     * valutare.
     *
     * @return motivo del blocco, vuoto se il rifiuto è possibile
     */
    public Optional<BloccoRicerca> bloccoRifiuto() {
        if (contattoInAttesa()) {
            return Optional.of(BloccoRicerca.CONTATTO_IN_ATTESA);
        }
        return opzioniEsaurite() ? Optional.empty() : Optional.of(BloccoRicerca.OPZIONI_DA_VALUTARE);
    }

    /** {@return perché l'interpello del Centro PICUS a distanza non è ancora possibile, vuoto se lo è} */
    public Optional<BloccoRicerca> bloccoInterpelloADistanza() {
        return localiEsauriti() ? Optional.empty() : Optional.of(BloccoRicerca.LOCALI_DA_VALUTARE);
    }

    /** {@return opzioni compatibili che il Banco può ancora valutare, senza gli erogatori ritirati} */
    public List<ErogatoreCandidato> compatibili() {
        if (compatibili == null) {
            compatibili = leggiCompatibili.get().stream().filter(o -> !ritirato(o.accountId())).toList();
        }
        return compatibili;
    }

    private List<ContattoDisponibilita> storico() {
        if (storico == null) {
            storico = List.copyOf(leggiStorico.get());
        }
        return storico;
    }

    private boolean haOpzioniNonDeclinate(List<ErogatoreCandidato> opzioni) {
        return opzioni.stream().anyMatch(opzione -> ultimoPer(opzione.accountId(), opzione.ambito())
                .map(ultimo -> ultimo.esito() != EsitoContatto.NON_DISPONIBILE).orElse(true));
    }

    private record Opzione(UUID erogatoreId, AmbitoContatto ambito) {}
}
