package it.unina.picus.richieste.interno.dominio;

/**
 * Categorie di dati identificativi sostituite nella descrizione di una richiesta (#257), con il nome mostrato nel
 * segnaposto. Riguardano solo i dati che identificano una persona: date, età, importi, luoghi e organizzazioni restano
 * leggibili perché danno al Banco il contesto del bisogno.
 */
public enum CategoriaDatoPersonale {
    /** Nome e cognome. */
    PERSONA("Persona"),
    /** Via o piazza. */
    INDIRIZZO("Indirizzo"),
    /** Indirizzo email, anche PEC. */
    EMAIL("Email"),
    /** Numero di telefono. */
    TELEFONO("Telefono"),
    /** Codice fiscale di una persona. */
    CODICE_FISCALE("Codice fiscale"),
    /** Partita IVA. */
    PARTITA_IVA("Partita IVA"),
    /** Numero di un documento di identità, di un passaporto o di una patente. */
    DOCUMENTO("Documento"),
    /** IBAN o numero di conto. */
    IBAN("IBAN"),
    /** Numero di una carta di pagamento. */
    CARTA_DI_PAGAMENTO("Carta di pagamento"),
    /** Scadenza di una carta di pagamento, mese e anno. */
    SCADENZA_CARTA("Scadenza carta"),
    /** Codice di sicurezza di una carta di pagamento (CVV, CVC). */
    CODICE_SICUREZZA("Codice di sicurezza"),
    /** Targa di un veicolo. */
    TARGA("Targa"),
    /** Dato personale di un tipo che PICUS non distingue: si sostituisce comunque. */
    ALTRO("Dato personale");

    private final String nome;

    CategoriaDatoPersonale(String nome) {
        this.nome = nome;
    }

    /**
     * Segnaposto di un valore della categoria.
     *
     * @param numero posizione del valore tra quelli distinti della categoria, da 1
     * @return segnaposto leggibile, per esempio {@code [Persona 1]}
     */
    public String segnaposto(int numero) {
        return "[" + nome + " " + numero + "]";
    }
}
