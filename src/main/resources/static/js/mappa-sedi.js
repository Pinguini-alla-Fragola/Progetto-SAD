/**
 * Dove stanno gli erogatori sulla mappa. Ogni OPT ha un'icona nella propria sede; gli operatori esterni pagati dal
 * Banco stanno sul municipio del comune in cui lavorano; gli operatori interni stanno tutti sul Banco Alimentare,
 * che è il Centro PICUS. Qui ci sono solo dati e calcoli, senza DOM, così si possono provare da soli.
 */
import { ultimiContatti, ultimoContatto } from './contatti-erogatori.js';
import { chiaviComuniErogatore, normalizzaChiaveComune } from './mappa-dati.js';
import { registraErrore } from './registro-errori.js';

/** Sede del Banco Alimentare Campania, che ospita il Centro PICUS: è sempre nello stesso punto. */
export const CENTRO_PICUS = Object.freeze({
    nome: 'Banco Alimentare Campania',
    descrizione: 'Centro PICUS',
    indirizzo: 'Piazza Don Luigi Giussani 1, Mercato San Severino (SA)',
    lonLat: Object.freeze([14.75283, 40.78591])
});

export const URL_MUNICIPI = '/dati/municipi-campania.json';
const URL_POSIZIONI_OPT = '/api/erogatori/opt/posizioni';

export const urlFotoOpt = (id, versione) =>
    `/api/erogatori/opt/${encodeURIComponent(id)}/foto?v=${encodeURIComponent(versione)}`;

export const urlPosizioniOpt = ids =>
    URL_POSIZIONI_OPT + '?' + ids.map(id => 'id=' + encodeURIComponent(id)).join('&');

/** Identificativi per richiesta: con 40 UUID l'URL resta sotto i 2 KB, lontano dai limiti di server e proxy. */
export const OPT_PER_BLOCCO_POSIZIONI = 40;
/** Richieste di posizioni aperte insieme, per non occupare tutte le connessioni del browser. */
export const BLOCCHI_POSIZIONI_IN_PARALLELO = 3;
export const AVVISO_SEDI_PARZIALI = 'Non siamo riusciti a leggere la sede di alcune OPT: sulla mappa compaiono '
    + 'sul municipio del loro comune. Ricarica la pagina per riprovare.';

/**
 * Sedi delle OPT indicate, lette a blocchi con poche richieste alla volta e unite per identificativo. Un blocco che
 * non risponde non cancella quelli già letti: il risultato dice solo che il dato è parziale.
 *
 * @param {string[]} ids identificativi delle OPT, anche ripetuti
 * @param {(url: string) => Promise<object[]>} leggi esegue la richiesta e restituisce l'elenco JSON
 * @param {{perBlocco?: number, inParallelo?: number}} [opzioni]
 * @returns {Promise<{posizioni: Map<string, object>, parziale: boolean}>}
 */
export async function caricaPosizioniOpt(ids, leggi, {
    perBlocco = OPT_PER_BLOCCO_POSIZIONI,
    inParallelo = BLOCCHI_POSIZIONI_IN_PARALLELO
} = {}) {
    const unici = [...new Set(ids.filter(Boolean))];
    const blocchi = [];
    for (let inizio = 0; inizio < unici.length; inizio += perBlocco) blocchi.push(unici.slice(inizio, inizio + perBlocco));
    const posizioni = new Map();
    let prossimo = 0;
    let parziale = false;
    const lavoratore = async () => {
        while (prossimo < blocchi.length) {
            const blocco = blocchi[prossimo++];
            try {
                const elenco = await leggi(urlPosizioniOpt(blocco));
                for (const posizione of Array.isArray(elenco) ? elenco : []) {
                    if (posizione?.accountId) posizioni.set(posizione.accountId, posizione);
                }
            } catch (causa) {
                registraErrore('Sedi delle OPT non disponibili', causa);
                parziale = true;
            }
        }
    };
    await Promise.all(Array.from({ length: Math.min(inParallelo, blocchi.length) }, lavoratore));
    return { posizioni, parziale };
}

const ESITI_IN_ORDINE = ['DISPONIBILE', 'IN_ATTESA', 'NON_DISPONIBILE'];

/**
 * Stato di un gruppo di erogatori, per il colore dell'icona: basta un disponibile per tutto il gruppo, poi conta
 * un'attesa; il gruppo è esaurito solo se tutti hanno risposto di no.
 *
 * @param {{ultimo: object|null}[]} voci
 * @returns {'disponibile'|'attesa'|'esaurito'|''}
 */
export function statoGruppo(voci) {
    const esiti = new Set(voci.map(v => v.ultimo?.esito).filter(Boolean));
    if (esiti.has(ESITI_IN_ORDINE[0])) return 'disponibile';
    if (esiti.has(ESITI_IN_ORDINE[1])) return 'attesa';
    if (voci.length && voci.every(v => v.ultimo?.esito === ESITI_IN_ORDINE[2])) return 'esaurito';
    return '';
}

/**
 * Raggruppa i candidati di una richiesta nelle sedi da disegnare.
 *
 * @param {object} dati
 * @param {object[]} dati.candidati candidati restituiti dal coordinamento
 * @param {object[]} [dati.contatti] contatti già registrati, per lo stato di ciascuno
 * @param {Map<string, object>} [dati.posizioniOpt] sede di ogni OPT, per identificativo
 * @param {Record<string, number[]>} [dati.municipi] posizione del municipio per codice ISTAT
 * @param {(chiave: string) => {codiceIstat?: string, nome?: string}|undefined} [dati.comune] dati del comune
 * @returns {object[]} sedi, ciascuna con le voci {candidato, ultimo} che contiene
 */
export function raggruppaSedi({ candidati = [], contatti = [], posizioniOpt = new Map(), municipi = {}, comune = () => undefined } = {}) {
    const ultimi = ultimiContatti(contatti);
    const banco = {
        id: 'banco', tipo: 'banco', lonLat: CENTRO_PICUS.lonLat, titolo: CENTRO_PICUS.nome,
        sottotitolo: CENTRO_PICUS.descrizione + ' · operatori interni', indirizzo: CENTRO_PICUS.indirizzo, voci: []
    };
    const municipiPerChiave = new Map();
    const optPerId = new Map();

    const posizioneMunicipio = chiave => {
        const istat = comune(chiave)?.codiceIstat || chiave;
        const punto = municipi[istat];
        return Array.isArray(punto) && punto.length === 2 ? punto : null;
    };

    for (const candidato of candidati) {
        const e = candidato?.erogatore;
        if (!e) continue;
        const voce = { candidato, ultimo: ultimoContatto(ultimi, e) };
        if (e.tipo === 'INTERNO_BANCO') {
            banco.voci.push(voce);
        } else if (e.tipo === 'ESTERNO_PAGATO_BANCO') {
            // Un operatore che lavora in più comuni vicini compare sul municipio di ognuno.
            for (const chiave of chiaviComuniErogatore(e)) {
                if (!municipiPerChiave.has(chiave)) {
                    const nome = comune(chiave)?.nome || chiave;
                    municipiPerChiave.set(chiave, {
                        id: 'municipio:' + chiave, tipo: 'municipio', chiave, lonLat: posizioneMunicipio(chiave),
                        titolo: 'Municipio di ' + nome, sottotitolo: 'Operatori esterni che lavorano a ' + nome, voci: []
                    });
                }
                municipiPerChiave.get(chiave).voci.push({ ...voce, comuneVoce: chiave });
            }
        } else if (e.tipo === 'OPT') {
            if (!optPerId.has(e.accountId)) {
                const chiave = normalizzaChiaveComune(e.comuneCodice);
                const posizione = posizioniOpt.get(e.accountId);
                const conSede = Number.isFinite(posizione?.latitudine) && Number.isFinite(posizione?.longitudine);
                optPerId.set(e.accountId, {
                    id: 'opt:' + e.accountId, tipo: 'opt', chiave,
                    lonLat: conSede ? [posizione.longitudine, posizione.latitudine] : posizioneMunicipio(chiave),
                    sedeIndicata: conSede,
                    titolo: e.nomeVisualizzato,
                    sottotitolo: 'Organizzazione partner · ' + (comune(chiave)?.nome || chiave),
                    indirizzo: conSede ? posizione.indirizzo : '',
                    foto: posizione?.fotoVersione != null ? urlFotoOpt(e.accountId, posizione.fotoVersione) : '',
                    voci: []
                });
            }
            optPerId.get(e.accountId).voci.push(voce);
        }
    }

    const sedi = [banco, ...municipiPerChiave.values(), ...optPerId.values()];
    for (const sede of sedi) sede.stato = statoGruppo(sede.voci);
    return sedi;
}

/**
 * Sposta di poco le icone che cadrebbero una sull'altra (per esempio più OPT nello stesso palazzo), disponendole
 * in cerchio intorno al punto comune. Lavora in pixel dello schermo, quindi va ricalcolata a ogni zoom.
 *
 * @param {{x:number, y:number}[]} punti posizioni sullo schermo, nello stesso ordine delle sedi
 * @param {number} distanzaMinima distanza sotto la quale due icone si toccano
 * @returns {{dx:number, dy:number}[]} spostamento da applicare a ciascun punto
 */
export function distanziaSovrapposti(punti, distanzaMinima) {
    const spostamenti = punti.map(() => ({ dx: 0, dy: 0 }));
    const assegnati = new Array(punti.length).fill(false);
    for (let i = 0; i < punti.length; i++) {
        if (assegnati[i]) continue;
        const gruppo = [i];
        for (let j = i + 1; j < punti.length; j++) {
            if (!assegnati[j] && Math.hypot(punti[j].x - punti[i].x, punti[j].y - punti[i].y) < distanzaMinima) gruppo.push(j);
        }
        if (gruppo.length < 2) continue;
        const raggio = distanzaMinima / (2 * Math.sin(Math.PI / gruppo.length));
        gruppo.forEach((indice, posizione) => {
            assegnati[indice] = true;
            const angolo = -Math.PI / 2 + (2 * Math.PI * posizione) / gruppo.length;
            spostamenti[indice] = {
                dx: punti[i].x - punti[indice].x + raggio * Math.cos(angolo),
                dy: punti[i].y - punti[indice].y + raggio * Math.sin(angolo)
            };
        });
    }
    return spostamenti;
}

/**
 * Riunisce le OPT troppo vicine sullo schermo in un solo gruppo con il loro numero: alla vista d'insieme decine di
 * icone si coprirebbero a vicenda. Ingrandendo, i gruppi si sciolgono nelle singole OPT. Municipi e Banco restano
 * sempre icone a sé.
 *
 * @param {object[]} sedi sedi con il punto già proiettato in {@code sede.punto}
 * @param {number} scala pixel per unità della mappa
 * @param {number} raggio distanza in pixel sotto la quale due OPT si riuniscono
 * @returns {object[]} sedi da disegnare: quelle singole e un gruppo per ogni insieme di OPT vicine
 */
export function raggruppaOptVicine(sedi, scala, raggio) {
    const risultato = [];
    const gruppi = [];
    for (const sede of sedi) {
        if (!sede.punto) continue;
        if (sede.tipo !== 'opt') {
            risultato.push(sede);
            continue;
        }
        const x = sede.punto[0] * scala;
        const y = sede.punto[1] * scala;
        const vicino = gruppi.find(g => Math.hypot(g.x - x, g.y - y) < raggio);
        if (vicino) {
            vicino.sedi.push(sede);
            const n = vicino.sedi.length;
            vicino.x += (x - vicino.x) / n;
            vicino.y += (y - vicino.y) / n;
        } else {
            gruppi.push({ x, y, sedi: [sede] });
        }
    }
    for (const gruppo of gruppi) {
        if (gruppo.sedi.length === 1) {
            risultato.unshift(gruppo.sedi[0]);
            continue;
        }
        const voci = gruppo.sedi.flatMap(sede => sede.voci);
        risultato.unshift({
            id: 'gruppo:' + gruppo.sedi.map(sede => sede.id).sort((a, b) => a.localeCompare(b)).join(','),
            tipo: 'gruppo',
            punto: [gruppo.x / scala, gruppo.y / scala],
            titolo: `${gruppo.sedi.length} OPT in questa zona`,
            sottotitolo: 'Ingrandisci la mappa per vederle una per una',
            sedi: gruppo.sedi,
            voci,
            stato: statoGruppo(voci)
        });
    }
    // Le OPT stanno sotto: municipi e Banco, meno numerosi, restano sempre raggiungibili.
    return risultato;
}
