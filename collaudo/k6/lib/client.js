import http from 'k6/http';
import { check } from 'k6';
import { BASE, HTTPS } from './config.js';
import { errori, errori5xx, troppeRichieste } from './metriche.js';

const jars = {}; // per VU: un cookie jar per sessione

export function nuovoJar(cookie = {}) {
  const jar = new http.CookieJar();
  for (const [nome, valore] of Object.entries(cookie)) jar.set(BASE, nome, valore, { path: '/', secure: HTTPS });
  return jar;
}

export function jarDi(s) {
  if (!jars[s.chiave]) jars[s.chiave] = nuovoJar(s.cookie);
  return jars[s.chiave];
}

export function cookieDi(jar) {
  const tutti = jar.cookiesForURL(`${BASE}/`);
  return Object.fromEntries(Object.entries(tutti).map(([nome, valori]) => [nome, valori[0]]));
}

/** Descrittore di richiesta, usabile da solo o in http.batch. */
export function richiesta(s, metodo, percorso, o = {}) {
  const pagina = !percorso.startsWith('/api/') && !percorso.startsWith('/banco/richieste/coda');
  const headers = { Accept: pagina ? 'text/html' : 'application/json', ...(o.headers || {}) };
  if (metodo !== 'GET') headers[s.csrfHeader] = s.csrf;
  let body = null;
  if (o.corpo !== undefined) {
    body = JSON.stringify(o.corpo);
    headers['Content-Type'] = 'application/json';
  }
  return {
    method: metodo,
    url: BASE + percorso,
    body,
    params: {
      jar: jarDi(s),
      headers,
      responseType: o.scarta ? 'none' : 'text', // il corpo non letto non occupa memoria nel generatore
      redirects: 0, // un 302 verso /login non deve sembrare un successo
      timeout: o.timeout || '30s',
      tags: { name: o.nome || `${metodo} ${percorso.split('?')[0]}`, ruolo: s.ruolo, ...(o.tags || {}) },
      responseCallback: http.expectedStatuses(...(o.attesi || [200])),
    },
  };
}

/** Controlla l'esito, aggiorna i contatori di errore e, se richiesto, il Trend. */
export function valuta(res, o = {}) {
  const attesi = o.attesi || [200];
  const ok = attesi.includes(res.status);
  errori.add(!ok);
  if (res.status === 429) troppeRichieste.add(1);
  if (res.status >= 500) errori5xx.add(1);
  check(res, { 'stato atteso': () => ok }, { operazione: o.nome || res.request.method });
  if (!ok && __ENV.DEBUG === '1') {
    console.warn(`${res.request.method} ${res.url} -> ${res.status} ${String(res.body).slice(0, 300)}`);
  }
  if (ok && o.trend) o.trend.add(res.timings.duration);
  return ok;
}

/** Esegue la richiesta e restituisce { res, ok, status }: l'oggetto Response di k6 non si modifica. */
export function chiama(s, metodo, percorso, o = {}) {
  const r = richiesta(s, metodo, percorso, o);
  const res = http.request(r.method, r.url, r.body, r.params);
  const ok = valuta(res, o);
  return { res, ok, status: res.status, body: res.body };
}

export function json(esito, percorso) {
  const res = esito && esito.res ? esito.res : esito;
  try {
    return percorso ? res.json(percorso) : res.json();
  } catch (_) {
    return undefined;
  }
}
