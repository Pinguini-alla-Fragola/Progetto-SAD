package it.unina.picus.utenze.interno.applicazione;

/** Uso di una passkey verificato da {@link CerimonieWebAuthn}: firma valida, utente verificato, contatore valido. */
record UsoVerificato(String credentialId, long contatore, boolean backupIdoneo, boolean backupAttivo) {
}
