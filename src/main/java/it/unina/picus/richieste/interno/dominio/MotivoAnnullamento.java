package it.unina.picus.richieste.interno.dominio;

import java.util.Objects;
import java.util.function.UnaryOperator;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;

/**
 * Motivo indicato da chi annulla una richiesta, nella forma in cui va registrato (#28, #257).
 *
 * <p>Un motivo {@link #scritto scritto} si registra come l'ha scritto chi annulla: alla registrazione se ne controllano
 * forma e identificativi, che non sono ammessi. Un motivo {@link #oscurato oscurato} ha superato il controllo della
 * forma prima dell'oscuramento: i dati personali sono già segnaposto, che possono superare la lunghezza ammessa per il
 * testo scritto, e non si controlla di nuovo. Il testo non compare in {@code toString}.</p>
 */
public final class MotivoAnnullamento {
    private final String testo;
    private final boolean oscurato;

    private MotivoAnnullamento(String testo, boolean oscurato) {
        this.testo = testo;
        this.oscurato = oscurato;
    }

    /**
     * Motivo da registrare come l'ha scritto chi annulla.
     *
     * @param testo motivo scritto, anche vuoto o {@code null}
     * @return motivo da validare alla registrazione
     */
    public static MotivoAnnullamento scritto(String testo) {
        return new MotivoAnnullamento(testo, false);
    }

    /**
     * Controlla la forma del motivo scritto e ne sostituisce i dati personali con segnaposto. L'oscuramento parte
     * solo per un motivo non vuoto e di forma valida.
     *
     * @param scritto motivo come l'ha scritto chi annulla
     * @param oscuramento sostituzione dei dati personali con segnaposto, per esempio {@code [Persona 1]}
     * @return motivo oscurato; un motivo vuoto resta scritto, perché non c'è nulla da oscurare
     * @throws DatiRichiestaNonValidiException se il motivo supera il limite o non è testo semplice
     */
    public static MotivoAnnullamento oscurato(String scritto, UnaryOperator<String> oscuramento) {
        RegoleAnnullamento.controllaForma(scritto);
        if (RegoleAnnullamento.eVuoto(scritto)) {
            return scritto(scritto);
        }
        return new MotivoAnnullamento(Objects.requireNonNull(oscuramento.apply(scritto), "motivo oscurato"), true);
    }

    /** {@return {@code true} se chi annulla non ha indicato un motivo} */
    public boolean vuoto() {
        return RegoleAnnullamento.eVuoto(testo);
    }

    /**
     * Testo da registrare con il primo annullamento.
     *
     * @return testo scritto o oscurato, {@code null} se il motivo è vuoto
     * @throws DatiRichiestaNonValidiException se un motivo scritto non supera
     *         {@link RegoleAnnullamento#motivoDaRegistrare}
     */
    String daRegistrare() {
        if (!oscurato) {
            return RegoleAnnullamento.motivoDaRegistrare(testo);
        }
        return testo;
    }

    @Override
    public boolean equals(Object altro) {
        return altro instanceof MotivoAnnullamento motivo && oscurato == motivo.oscurato
                && Objects.equals(testo, motivo.testo);
    }

    @Override
    public int hashCode() {
        return Objects.hash(testo, oscurato);
    }

    /** {@return descrizione senza il testo, che non deve finire nei log né negli errori} */
    @Override
    public String toString() {
        if (vuoto()) {
            return "MotivoAnnullamento[assente]";
        }
        return "MotivoAnnullamento[" + (oscurato ? "oscurato" : "scritto") + "]";
    }
}
