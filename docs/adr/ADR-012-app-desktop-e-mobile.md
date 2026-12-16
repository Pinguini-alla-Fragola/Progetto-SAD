# ADR-012 · Applicazioni desktop e mobile basate sulla webapp

- **Stato** Accettato
- **Data di registrazione** 2026-12-09
- **Riferimenti** [App desktop e mobile](../altro/app-desktop-e-mobile.md)

## Problema

PICUS deve essere utilizzabile sia da computer sia da smartphone. Sviluppare applicazioni indipendenti per ogni piattaforma aumenterebbe i costi di sviluppo e manutenzione.

## Decisione

Le applicazioni installabili utilizzano la stessa interfaccia web di PICUS.

Il progetto impiega **Electron** per Windows, macOS e Linux e **Capacitor** per Android e iOS, integrando le funzionalità specifiche dei dispositivi.

## Conseguenze

Le modifiche all’interfaccia web sono disponibili anche nelle applicazioni installate. L’utilizzo richiede una connessione a Internet e le modifiche alle funzionalità specifiche dei dispositivi possono richiedere una nuova versione dell’app.
