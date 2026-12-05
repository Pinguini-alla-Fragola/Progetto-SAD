package it.unina.picus.catalogo.interno.dominio;

import it.unina.picus.catalogo.api.FasceOpt.DatiFascia;
import it.unina.picus.catalogo.api.FasceOpt.Fascia;
import it.unina.picus.catalogo.api.FasceOpt.Modalita;
import it.unina.picus.catalogo.api.FasceOpt.Ricorrenza;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Regole delle fasce pubblicate da una OPT: validazione dei dati, modalità ammesse e limiti per misura.
 *
 * <p>Le modalità seguono le regole di erogazione già approvate (#49): il remoto è riservato al Centro PICUS,
 * quindi una OPT pubblica soltanto fasce in presenza. Estendere la regola, come previsto dalla decisione aperta
 * della #264, significa cambiare soltanto {@link #MODALITA_OPT}.</p>
 */
public final class RegoleFasce {

    /** Fasce pubblicabili da una OPT per ciascuna misura che offre. */
    public static final int MASSIMO_PER_MISURA = 20;

    private static final Set<Modalita> MODALITA_OPT = EnumSet.of(Modalita.IN_PRESENZA);

    private RegoleFasce() {
    }

    /**
     * Valida i dati di una fascia raccogliendo tutti gli errori e porta gli orari al minuto.
     *
     * @param dati dati indicati dalla OPT
     * @return dati normalizzati
     * @throws DatiFasciaNonValidiException se uno o più campi mancano o non sono ammessi
     */
    public static DatiFascia valida(DatiFascia dati) {
        Map<String, String> errori = new LinkedHashMap<>();
        LocalTime inizio = alMinuto(dati.oraInizio());
        LocalTime fine = alMinuto(dati.oraFine());
        verificaCadenza(dati.ricorrenza(), dati.giorni(), errori);
        verificaOrari(inizio, fine, errori);
        verificaModalita(dati.modalita(), errori);
        verificaValidita(dati.dal(), dati.al(), errori);
        if (!errori.isEmpty()) {
            throw new DatiFasciaNonValidiException(errori);
        }
        return new DatiFascia(dati.ricorrenza(), dati.giorni(), inizio, fine, dati.modalita(), dati.dal(), dati.al());
    }

    /**
     * Verifica che una nuova fascia rientri nel limite della misura e non ripeta una fascia esistente.
     *
     * @param esistenti fasce già pubblicate per la misura
     * @param nuova dati validati della nuova fascia
     * @throws ConflittoFasceException se il limite è raggiunto o esiste una fascia uguale
     */
    public static void verificaAggiunta(List<Fascia> esistenti, DatiFascia nuova) {
        if (esistenti.size() >= MASSIMO_PER_MISURA) {
            throw new ConflittoFasceException("Hai raggiunto il numero massimo di fasce per questa misura");
        }
        verificaUnica(esistenti.stream().map(Fascia::dati).toList(), nuova);
    }

    /**
     * Verifica che la fascia modificata sia della misura e non ripeta un'altra sua fascia.
     *
     * @param esistenti fasce già pubblicate per la misura
     * @param fasciaId fascia da modificare
     * @param nuova dati validati della fascia
     * @throws FasciaNonTrovataException se la fascia non è tra quelle della misura
     * @throws ConflittoFasceException se un'altra fascia ha gli stessi dati
     */
    public static void verificaModifica(List<Fascia> esistenti, long fasciaId, DatiFascia nuova) {
        if (esistenti.stream().noneMatch(fascia -> fascia.id() == fasciaId)) {
            throw new FasciaNonTrovataException();
        }
        verificaUnica(esistenti.stream().filter(fascia -> fascia.id() != fasciaId).map(Fascia::dati).toList(), nuova);
    }

    private static void verificaUnica(List<DatiFascia> altre, DatiFascia nuova) {
        if (altre.contains(nuova)) {
            throw new ConflittoFasceException("Esiste già una fascia uguale per questa misura");
        }
    }

    private static void verificaCadenza(Ricorrenza ricorrenza, Set<DayOfWeek> giorni, Map<String, String> errori) {
        if (ricorrenza == null) {
            errori.put("ricorrenza", "Scegli la cadenza della fascia");
        } else if (ricorrenza == Ricorrenza.SETTIMANALE && giorni.isEmpty()) {
            errori.put("giorni", "Scegli almeno un giorno della settimana");
        } else if (ricorrenza != Ricorrenza.SETTIMANALE && !giorni.isEmpty()) {
            errori.put("giorni", "Indica i giorni solo per la cadenza settimanale");
        }
    }

    private static void verificaOrari(LocalTime inizio, LocalTime fine, Map<String, String> errori) {
        if (inizio == null) {
            errori.put("oraInizio", "Indica l'orario di inizio");
        }
        if (fine == null) {
            errori.put("oraFine", "Indica l'orario di fine");
        } else if (inizio != null && !fine.isAfter(inizio)) {
            errori.put("oraFine", "Indica un orario di fine successivo a quello di inizio");
        }
    }

    private static void verificaModalita(Modalita modalita, Map<String, String> errori) {
        if (modalita == null) {
            errori.put("modalita", "Scegli la modalità della fascia");
        } else if (!MODALITA_OPT.contains(modalita)) {
            errori.put("modalita", "Le OPT possono pubblicare soltanto fasce in presenza");
        }
    }

    private static void verificaValidita(LocalDate dal, LocalDate al, Map<String, String> errori) {
        if (dal == null) {
            errori.put("dal", "Indica il primo giorno di validità");
        } else if (al != null && al.isBefore(dal)) {
            errori.put("al", "Indica un ultimo giorno di validità non precedente al primo");
        }
    }

    private static LocalTime alMinuto(LocalTime orario) {
        return orario == null ? null : orario.truncatedTo(ChronoUnit.MINUTES);
    }
}
