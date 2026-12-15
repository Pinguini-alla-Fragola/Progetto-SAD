// Account creati dagli script della repo (scripts/db). Se cambiano gli script, va aggiornato questo file.
const serie = (quanti, fn) => Array.from({ length: quanti }, (_, i) => fn(i + 1));
const nnn = (n, cifre) => String(n).padStart(cifre, '0');

// UtenzeDemo.java + demo-coordinamento.sql
export const BASE_DEMO = { banco: 'banco@picus.test', opt: ['opt-a@picus.test', 'opt-b@picus.test'], operatore: 'operatore@picus.test' };
// demo-opt-mappa.sql: 450 OPT e 60 operatori; solo i primi 3 di ciascuno nascono con la password.
export const OPT_SIMULAZIONE = serie(450, (n) => `opt-mappa-${nnn(n, 3)}@example.invalid`);
export const OPERATORI_SIMULAZIONE = serie(60, (n) => `operatore-demo-${nnn(n, 2)}@example.invalid`);
// Dalla PR #695 (demo-opt-mappa.sql) tutte le 450 OPT sintetiche ricevono la password del profilo demo;
// gli operatori da 04 a 60 la ricevono solo con strumenti/abilita-account-simulazione.sql.
export const CON_PASSWORD_DI_SERIE = new Set([BASE_DEMO.banco, ...BASE_DEMO.opt, BASE_DEMO.operatore,
  ...OPT_SIMULAZIONE, ...OPERATORI_SIMULAZIONE.slice(0, 3)]);

// Casi sugli orari della PR #695 completati dalla #704 (in main), tutti a Napoli (numero = n di opt-mappa-NNN@example.invalid):
//   265: M01 martedì 09-12 e 14-17, giovedì 09-12; M02 mercoledì 15-18, venerdì 10-12; due conferme e una proposta
//   255: M01 martedì 14-18, venerdì 09:30-12:30; una conferma
//   256: M01 con due fasce (giovedì 10:00-12:30, venerdì 14:00-17:00; seed #704 in main, vincolo #681); una pratica in programmazione
// Le pratiche dedicate sono inviate da opt-a@picus.test e iniziano con "[Demo]".
export const OPT_ORARI = [265, 255, 256].map((n) => `opt-mappa-${nnn(n, 3)}@example.invalid`);
export const TITOLARE_ORARI = BASE_DEMO.opt[0];


// Codici delle misure attese dalla fixture orari: preparazione.js ne ricava la mappa codice -> id da /api/catalogo/misure.
export const MISURE_FIXTURE = ['M01', 'M02'];
