package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.richieste.interno.dominio.ImprontaDescrizione;

/**
 * Descrizione di un invio come l'ha scritta la OPT, accanto ai dati da registrare che possono contenerla oscurata.
 * Resta in memoria solo durante l'invio: riconosce i ritenti e dice se il testo si salva in chiaro.
 *
 * @param testo descrizione normalizzata scritta dalla OPT, oppure {@code null}
 * @param impronta impronta del testo, oppure {@code null} senza riferimento di invio, senza descrizione o per un invio
 *                 che non passa da {@link InvioConOscuramento}
 * @param daRicontrollare {@code true} se il testo si salva così com'è perché l'oscuramento risultava disattivato: prima
 *                        di inserirlo si ricontrolla l'impostazione nella transazione di scrittura
 */
public record DescrizioneScritta(String testo, ImprontaDescrizione impronta, boolean daRicontrollare) {

    /** {@return rappresentazione senza il testo, che non deve finire nei log né negli errori} */
    @Override
    public String toString() {
        return "DescrizioneScritta[testo=" + (testo == null ? "assente" : "presente") + ", impronta=" + impronta
                + ", daRicontrollare=" + daRicontrollare + "]";
    }
}
