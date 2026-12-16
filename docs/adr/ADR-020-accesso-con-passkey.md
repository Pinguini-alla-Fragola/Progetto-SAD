# ADR-020 · Autenticazione tramite passkey

- **Stato** Accettato
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #349](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/349) · [PR #430](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/430) · [PR #454](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/454) · [Collaudo passkey](../altro/collaudo-passkey.md)

## Problema

L’utilizzo delle sole password può rendere meno agevole l’accesso frequente a PICUS ed esporre gli utenti ai rischi legati alla gestione delle credenziali.

## Decisione

PICUS permette agli utenti di accedere tramite email e password oppure mediante una **passkey**, utilizzando lo standard **WebAuthn**.

L’utente può confermare la propria identità attraverso i sistemi di verifica disponibili sul dispositivo. Il Banco può utilizzare una passkey anche per sbloccare le impostazioni.

## Conseguenze

L’accesso risulta più semplice sui dispositivi compatibili. PICUS conserva le informazioni necessarie per verificare la passkey, mentre gli eventuali dati biometrici rimangono sul dispositivo.
