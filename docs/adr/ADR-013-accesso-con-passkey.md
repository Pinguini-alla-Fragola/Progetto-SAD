# ADR-013 · Autenticare gli utenti con passkey WebAuthn

- **Stato** Proposta
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #349](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/349) · [PR #430](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/430) · [PR #454](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/454) · [Collaudo passkey](../collaudo-passkey.md)

## Problema

Banco, OPT e operatori devono poter accedere con il proprio dispositivo. Per le impostazioni del Banco serve anche una nuova verifica dell’identità quando la sezione viene aperta.

## Decisione

Affiancare le passkey WebAuthn all’accesso con password. Il server usa la libreria Yubico per verificare la risposta del dispositivo a una sfida associata alla sessione e all’origine del servizio. PICUS conserva la chiave pubblica e i metadati della credenziale. Il Banco può usare una propria passkey anche per sbloccare le impostazioni.

## Conseguenze

Chiavi private e dati biometrici restano fuori da PICUS. Le credenziali sono legate al dominio pubblico e un cambio di dominio richiede una nuova registrazione. Il percorso con password e il relativo recupero restano disponibili.
