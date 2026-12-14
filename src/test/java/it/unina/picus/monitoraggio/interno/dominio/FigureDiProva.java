package it.unina.picus.monitoraggio.interno.dominio;

import java.util.List;
import java.util.UUID;

/**
 * Le tre figure professionali che la migrazione V89 mette nell'elenco, con gli stessi identificativi, per i test che
 * compilano una scheda senza passare dalle impostazioni del Banco.
 */
public final class FigureDiProva {

    /** Assistente sociale, prima dell'elenco. */
    public static final UUID ASSISTENTE_SOCIALE = UUID.fromString("6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0001");
    /** Psicologo, seconda dell'elenco. */
    public static final UUID PSICOLOGO = UUID.fromString("6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0002");
    /** Mediatore socio culturale, terza dell'elenco. */
    public static final UUID MEDIATORE = UUID.fromString("6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0003");

    private FigureDiProva() {
    }

    /**
     * @return le tre figure del modello, attive e nell'ordine della migrazione
     */
    public static List<FiguraProfessionale> delModello() {
        return List.of(new FiguraProfessionale(ASSISTENTE_SOCIALE, "Assistente sociale", true),
                new FiguraProfessionale(PSICOLOGO, "Psicologo", true),
                new FiguraProfessionale(MEDIATORE, "Mediatore socio culturale", true));
    }

    /**
     * @return l'elenco iniziale, alla revisione zero
     */
    public static FigureProfessionali elencoIniziale() {
        return new FigureProfessionali(delModello(), 0);
    }
}
