# ADR-020 · Autenticare gli utenti con passkey WebAuthn

- **Stato** Proposta
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #349](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/349) · [PR #430](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/430) · [PR #454](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/454) · [Collaudo passkey](../collaudo-passkey.md)

## Decisione

**Banco, OPT e operatori possono accedere con una passkey oppure con email
e password.** Il Banco può anche usare una sua passkey per sbloccare le
impostazioni. Questa seconda verifica serve anche quando la sessione è già
aperta.

1. Per registrare una passkey, l’utente conferma la password del proprio
   account e completa la verifica sul dispositivo.
2. A ogni accesso con passkey, PICUS genera una richiesta di verifica
   monouso, detta *sfida*, legata alla sessione e valida cinque minuti.
3. Il dispositivo firma la risposta. Il server usa la libreria Yubico per
   verificare la firma, la sfida, l’origine e il dominio. Se l’account è
   attivo e la verifica riesce, apre la sessione con il ruolo dell’utente.

## Quali dati restano in PICUS

Il server conserva la chiave pubblica e i metadati della credenziale.
La chiave privata e gli eventuali dati biometrici restano fuori da PICUS.
Se cambia il dominio a cui sono associate le credenziali, gli utenti devono
registrarle di nuovo. Per l’app Android vale anche l’[associazione fra sito
e app firmata](ADR-012-app-desktop-e-mobile.md).

Per rimuovere una passkey serve la password. Se l’utente dimentica la password,
può recuperarla tramite email. Completare il recupero elimina tutte le passkey
dell’account. Cambiare la password conoscendo quella attuale le conserva.
Le [regole di accesso](../requirements/regole-accessi.md#passkey) riportano
i limiti e gli esiti di errore.
