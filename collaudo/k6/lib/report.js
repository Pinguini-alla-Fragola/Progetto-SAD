import { BASE, PROFILO, SCRITTURE, GATE_EMAIL } from './config.js';

const ms = (v) => (v === undefined ? '-' : v.toFixed(0));
const pct = (v) => (v === undefined ? '-' : `${(v * 100).toFixed(2)}%`);

export function riepilogo(data, tappe = []) {
  const m = data.metrics;
  const v = (nome, campo) => (m[nome] && m[nome].values ? m[nome].values[campo] : undefined);
  const righe = [
    `# PICUS: esito del profilo \`${PROFILO}\``, '',
    ...(v('iterations', 'count') ? [] : ['> **TEST NON ESEGUITO**: nessuna iterazione completata (preparazione fallita o interrotta). '
      + 'Le soglie qui sotto non sono significative.', '']),
    `- Data: ${new Date().toISOString()}`,
    `- Obiettivo: ${BASE} (${GATE_EMAIL ? 'con' : 'senza'} gateway a inviti)`,
    `- Scritture: ${SCRITTURE ? 'sì' : 'no'}`,
    `- Durata: ${(data.state.testRunDurationMs / 60000).toFixed(1)} min, preparazione compresa`,
    `- Dati presenti: ${v('dati_richieste_totali', 'value') ?? '-'} richieste, ${v('dati_account_opt', 'value') ?? '-'} OPT, `
      + `${v('dati_account_operatori', 'value') ?? '-'} operatori (QS-03: 2000 / 450 / 100)`,
    '', '## Tempi di risposta (ms)', '',
    '| Metrica | n | p50 | p90 | p95 | p99 | max |', '|---|--:|--:|--:|--:|--:|--:|',
  ];
  for (const nome of Object.keys(m).filter((n) => (n.startsWith('tempo_') || n.startsWith('sonda_')) && !n.includes('{gradino:')).sort()) {
    const x = m[nome].values;
    if (!x || !x.count) continue;
    righe.push(`| ${nome} | ${x.count} | ${ms(x.med)} | ${ms(x['p(90)'])} | ${ms(x['p(95)'])} | ${ms(x['p(99)'])} | ${ms(x.max)} |`);
  }

  righe.push('', '## Affidabilità e capacità', '',
    `- Richieste HTTP: ${v('http_reqs', 'count') ?? 0} (${(v('http_reqs', 'rate') || 0).toFixed(1)}/s di media)`,
    `- Errori del servizio: ${pct(v('errori_servizio', 'rate'))}; 5xx: ${v('risposte_5xx', 'count') || 0}; 429: ${v('risposte_429', 'count') || 0}`,
    `- Iterazioni non avviate dal generatore: ${v('dropped_iterations', 'count') || 0}`,
    `- Memoria e CPU del generatore: da controllare a parte; se sono sature i tempi non misurano PICUS`,
    `- Flussi SSE tenuti: ${pct(v('sse_tenuto', 'rate'))}; rifiutati con 503: ${v('sse_rifiutati_503', 'count') || 0}`,
    `- Cicli completi: ${v('cicli_completati', 'count') || 0}; interrotti: ${v('cicli_interrotti', 'count') || 0}`,
    `- Invii confermati: ${v('richieste_confermate', 'count') || 0}; duplicati: ${v('invii_duplicati', 'count') || 0}; `
      + `persi: ${v('invii_persi', 'count') || 0}; saltati: ${v('invii_saltati', 'count') || 0}`,
    `- Violazioni di isolamento: ${v('violazioni_isolamento', 'count') || 0}`);

  const daVerificare = v('rettifiche_da_verificare', 'count') || 0;
  if (daVerificare) {
    righe.push(`- **RETTIFICHE DA VERIFICARE: ${daVerificare}**. Il ripristino non è stato eseguito o non è certo: `
      + 'controlla a mano configurazione-opt e configurazione-schede (dettagli nel log del teardown, righe "[rettifiche]").');
  }
  const controlliFixture = v('controlli_fixture_orari', 'count') || 0;
  const nonVerificata = v('fixture_orari_non_verificata', 'count') || 0;
  righe.push(controlliFixture && !nonVerificata
    ? `- Fixture orari #695: ${controlliFixture} controlli, ${v('orari_incoerenti', 'count') || 0} incoerenti`
    : '- Fixture orari #695: **scenario non verificato** (fixture esclusa o OPT dei casi non in uso)');

  const prima = v('richieste_opt_prima', 'value');
  const dopo = v('richieste_opt_dopo', 'value');
  if (prima !== undefined && dopo !== undefined) {
    const nuove = dopo - prima;
    const attese = v('richieste_confermate', 'count') || 0;
    const giudizio = nuove === attese ? 'coincide' : nuove < attese ? 'MANCANO RICHIESTE'
      : 'ci sono richieste in più (invii senza conferma, duplicati o traffico esterno)';
    righe.push(`- Riconciliazione archivio: +${nuove} richieste contro ${attese} conferme, ${giudizio}`);
  }

  const gradini = tappe.filter((t) => !t.etichetta.startsWith('salita') && v(`http_reqs{gradino:${t.etichetta}}`, 'count'));
  if (gradini.length) {
    let fatica;
    righe.push('', '## Gradini di carico (tenuta, salite escluse)', '',
      '| Gradino | richieste/s | errori | p95 percorso | p95 consultazione | p95 coda | stato |', '|---|--:|--:|--:|--:|--:|---|');
    for (const t of gradini) {
      const g = (nome, campo) => v(`${nome}{gradino:${t.etichetta}}`, campo);
      const errori = g('errori_servizio', 'rate') || 0;
      const peggiore = Math.max(...['tempo_percorso', 'tempo_consultazione', 'tempo_apertura_coda'].map((n) => g(n, 'p(95)') || 0));
      const stato = errori > 0.05 || peggiore > 10000 ? 'in crisi' : errori > 0.01 || peggiore > 2000 ? 'fatica' : 'ok';
      if (stato !== 'ok' && !fatica) fatica = t.etichetta;
      righe.push(`| ${t.etichetta} | ${(g('http_reqs', 'count') / t.secondi).toFixed(1)} | ${pct(errori)} | ${ms(g('tempo_percorso', 'p(95)'))} `
        + `| ${ms(g('tempo_consultazione', 'p(95)'))} | ${ms(g('tempo_apertura_coda', 'p(95)'))} | ${stato} |`);
    }
    righe.push('', fatica ? `**Primo gradino in cui PICUS fatica: ${fatica}** (p95 oltre 2 s o errori oltre 1%).`
      : 'Nessun gradino eseguito supera p95 2 s o 1% di errori.',
      'Il gradino è il numero di utenti (profilo utenti), di flussi (connessioni) o di iterazioni/s (stress, breakpoint).');
  }

  righe.push('', '## Soglie', '', '| Metrica | Soglia | Esito |', '|---|---|---|');
  for (const [nome, metrica] of Object.entries(m).sort()) {
    for (const [soglia, esito] of Object.entries(metrica.thresholds || {})) {
      if (/>=0$/.test(soglia)) continue; // righe informative per gradino
      righe.push(`| ${nome} | \`${soglia}\` | ${esito.ok ? 'ok' : '**NON rispettata**'} |`);
    }
  }
  return `${righe.join('\n')}\n`;
}
