// Suite di carico e stress per PICUS. Uso: ./run.sh <profilo>
import exec from 'k6/execution';
import { sleep } from 'k6';
import { SCRITTURE, ABILITA_RETTIFICHE, SETUP_TIMEOUT } from './lib/config.js';
import { profilo } from './lib/profili.js';
import { OPT_ORARI } from './lib/dati.js';
import { prepara, smonta, sessioneDi } from './lib/preparazione.js';
import { riepilogo } from './lib/report.js';
import * as flussi from './lib/flussi.js';
import { verificaFixtureOrari } from './lib/flussi-orari.js';

const scelto = profilo();

export const options = {
  scenarios: scelto.scenarios,
  // Se la suite apre le rettifiche, un ripristino da verificare rende rossa la prova.
  thresholds: { ...scelto.thresholds, ...(SCRITTURE && ABILITA_RETTIFICHE ? { rettifiche_da_verificare: ['count==0'] } : {}) },
  setupTimeout: SETUP_TIMEOUT,
  teardownTimeout: '5m',
  summaryTrendStats: ['count', 'min', 'med', 'avg', 'p(90)', 'p(95)', 'p(99)', 'max'],
  userAgent: 'picus-collaudo-k6',
  discardResponseBodies: false,
};

export const setup = () => ({ ...prepara(), tappe: scelto.tappe || [] });
export const teardown = (data) => smonta(data);

export const { giornata, giornataEtichettata, picco, consultazione, cicloCompleto, flussoSse, sonda,
  operazioniPesanti, copertura } = flussi;

/** Smoke: ogni percorso una volta, per controllare che script e applicazione siano allineati. */
export function verifica(data) {
  flussi.sonda(data);
  for (const ruolo of ['banco', 'opt', 'operatore']) flussi.scaricaRisorse(data, ruolo);
  flussi.giornataBanco(sessioneDi(data, 'banco', 0));
  flussi.consultaOpt(sessioneDi(data, 'opt', 0));
  flussi.consultaOperatore(sessioneDi(data, 'operatore', 0));
  // Percorsi sugli orari e sugli appuntamenti (PR #695), per ogni ruolo e per le OPT dei casi di Napoli.
  flussi.flussoUtente(data, sessioneDi(data, 'banco', 0));
  flussi.flussoUtente(data, sessioneDi(data, 'opt', 0));
  flussi.flussoUtente(data, sessioneDi(data, 'operatore', 0));
  for (const s of data.sessioni.opt) if (OPT_ORARI.includes(s.email)) flussi.flussoUtente(data, s);
  if (SCRITTURE) {
    flussi.cicloCompleto(data);
    flussi.inviaScheda(sessioneDi(data, 'operatore', 0));
    flussi.inviaScheda(sessioneDi(data, 'opt', 0));
  }
  // Fixture #695: verifica esplicita di tutte e tre le OPT dei casi (o segnalazione di scenario non verificato).
  verificaFixtureOrari(data);
  for (let i = 0; i < 7; i++) {
    flussi.operazioniPesanti(data, i);
    sleep(1);
  }
  exec.vu.metrics.tags.fase = 'sse';
  flussi.flussoSse(data);
}

export function handleSummary(data) {
  const testo = riepilogo(data, scelto.tappe);
  const cartella = __ENV.RISULTATI || '.';
  return {
    stdout: `\n${testo}\n`,
    [`${cartella}/riepilogo.md`]: testo,
    [`${cartella}/metriche.json`]: JSON.stringify(data, null, 2),
  };
}
