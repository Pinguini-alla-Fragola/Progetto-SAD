package it.unina.picus.rendicontazione.dominio;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import it.unina.picus.rendicontazione.comune.Testo;
import it.unina.picus.rendicontazione.comune.Testo.Impaginazione;

/**
 * Regole dell'elenco delle figure professionali che il Banco salva tutto insieme: ogni figura ha un nome, unico senza
 * badare alle maiuscole, e uno stato; almeno una resta attiva, altrimenti gli operatori non potrebbero inviare la
 * scheda. Una figura che manca nell'elenco ricevuto si elimina, ma solo se nessuna scheda la dichiara: una figura usata
 * si disattiva. Le tre del modello del committente seguono le stesse regole delle altre.
 */
public final class RegoleFigure {

    /** Figure al massimo nell'elenco. */
    public static final int MASSIMO_FIGURE = 50;
    /** Caratteri al massimo del nome di una figura. */
    public static final int LUNGHEZZA_NOME = 80;

    private static final String FIGURE = "figure";

    private RegoleFigure() {
    }

    /**
     * Una figura dell'elenco così come la invia il Banco: ogni valore può mancare.
     *
     * @param id figura già nell'elenco; {@code null} per una figura nuova
     * @param nome nome della figura
     * @param attiva se gli operatori la possono scegliere
     */
    public record FiguraRicevuta(UUID id, String nome, Boolean attiva) {}

    /**
     * Controlla l'elenco ricevuto rispetto a quello in vigore.
     *
     * @param ricevute elenco inviato dal Banco, nell'ordine voluto
     * @param attuali elenco in vigore
     * @param usi schede che dichiarano ogni figura
     * @param nuovoId identificativo per ogni figura nuova
     * @return il nuovo elenco, con i nomi senza spazi superflui
     * @throws DatiSchedaNonValidiException con un messaggio per ogni campo da correggere
     * @throws ConflittoMonitoraggioException se l'elenco toglie una figura che una scheda dichiara
     */
    public static List<FiguraProfessionale> verifica(List<FiguraRicevuta> ricevute, FigureProfessionali attuali,
            Map<UUID, Long> usi, Supplier<UUID> nuovoId) {
        ErroriCampi errori = new ErroriCampi();
        if (ricevute == null) {
            errori.aggiungi(FIGURE, "Indica l'elenco delle figure professionali.");
            errori.lancia();
        }
        if (ricevute.size() > MASSIMO_FIGURE) {
            errori.aggiungi(FIGURE, "Usa al massimo " + MASSIMO_FIGURE + " figure professionali.");
            errori.lancia();
        }
        List<FiguraProfessionale> figure = new ArrayList<>();
        Set<UUID> idVisti = new HashSet<>();
        Set<String> nomiVisti = new HashSet<>();
        for (int indice = 0; indice < ricevute.size(); indice++) {
            FiguraRicevuta ricevuta = ricevute.get(indice);
            String campo = FIGURE + "[" + indice + "].";
            if (ricevuta == null) {
                errori.aggiungi(FIGURE + "[" + indice + "]", "Indica nome e stato della figura.");
                continue;
            }
            UUID id = id(ricevuta.id(), attuali, idVisti, campo, errori);
            String nome = nome(ricevuta.nome(), nomiVisti, campo, errori);
            if (ricevuta.attiva() == null) {
                errori.aggiungi(campo + "attiva", "Indica se la figura si può scegliere.");
            }
            figure.add(new FiguraProfessionale(id == null ? nuovoId.get() : id, nome,
                    Boolean.TRUE.equals(ricevuta.attiva())));
        }
        if (figure.stream().noneMatch(FiguraProfessionale::attiva)) {
            errori.aggiungi(FIGURE,
                    "Lascia attiva almeno una figura: senza, gli operatori non possono inviare la scheda.");
        }
        errori.lancia();
        verificaEliminate(attuali, idVisti, usi);
        return List.copyOf(figure);
    }

    private static UUID id(UUID id, FigureProfessionali attuali, Set<UUID> visti, String campo, ErroriCampi errori) {
        if (id == null) {
            return null;
        }
        if (attuali.cerca(id).isEmpty()) {
            errori.aggiungi(campo + "id", "Questa figura non è più nell'elenco: ricarica le figure.");
        } else if (!visti.add(id)) {
            errori.aggiungi(campo + "id", "Questa figura compare due volte.");
        }
        return id;
    }

    private static String nome(String ricevuto, Set<String> visti, String campo, ErroriCampi errori) {
        String nome = ricevuto == null ? "" : Normalizer.normalize(ricevuto, Normalizer.Form.NFC)
                .replaceAll("[\\p{Z}\\s]+", " ").strip();
        if (nome.isEmpty()) {
            errori.aggiungi(campo + "nome", "Indica il nome della figura.");
        } else if (Testo.lunghezza(nome) > LUNGHEZZA_NOME
                || nome.codePoints().anyMatch(c -> Character.getType(c) == Character.FORMAT)
                || Testo.contieneCaratteriDiControllo(nome, Impaginazione.VIETATA)) {
            errori.aggiungi(campo + "nome",
                    "Usa al massimo " + LUNGHEZZA_NOME + " caratteri, senza caratteri speciali.");
        } else if (!visti.add(nome.toLowerCase(Locale.ROOT))) {
            errori.aggiungi(campo + "nome", "C'è già una figura con questo nome.");
        }
        return nome;
    }

    private static void verificaEliminate(FigureProfessionali attuali, Set<UUID> rimaste, Map<UUID, Long> usi) {
        for (FiguraProfessionale figura : attuali.figure()) {
            long schede = usi.getOrDefault(figura.id(), 0L);
            if (!rimaste.contains(figura.id()) && schede > 0) {
                throw new ConflittoMonitoraggioException("«" + figura.nome() + "» è dichiarata in "
                        + (schede == 1 ? "una scheda" : schede + " schede")
                        + ": non si può eliminare, si può disattivare. Ricarica le figure e riprova.");
            }
        }
    }
}
