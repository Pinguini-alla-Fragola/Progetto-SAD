package it.unina.picus.utenze.interno.applicazione;

/** Credenziale verificata da {@link CerimonieWebAuthn}, pronta da salvare: i valori binari sono in base64url. */
record CredenzialeRegistrata(String credentialId, String chiavePubblica, long contatore, String userHandle,
        boolean backupIdoneo, boolean backupAttivo) {
}
