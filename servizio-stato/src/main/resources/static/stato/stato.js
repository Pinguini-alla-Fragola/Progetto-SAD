/**
 * Pagina pubblica sullo stato dei servizi (#299, #302, #305, #308). Legge il file dei dati pubblici indicato da
 * data-sorgente e mostra riepilogo, servizi, incidenti e manutenzioni. Stati, soglie e scadenze li decide il server:
 * qui si rappresentano con testo e segno, leggibili anche senza distinguere i colori. Nessuna dipendenza dal resto
 * dell'applicazione, così la pagina resta consultabile anche quando PICUS non risponde.
 */
import { calendario, andamento, chiudiGiorno, collegaGiorni, giornoItaliano, ripristinaSelezione } from './andamento.js?v=5';
import {
    cronologia, el, etichetta, fatti, FUSO_PREDEFINITO, MANUTENZIONE, nomiServizi, riempi, scheda, SERVIZIO, statoDi,
    statoIncidente
} from './vista.js';

const AGGIORNAMENTO_MS = 60_000;
const AGGIORNAMENTO = 'La pagina si aggiorna ogni minuto.';
const GIORNO = { day: 'numeric', month: 'short', year: 'numeric' };
const ORA = { hour: '2-digit', minute: '2-digit' };

const RIEPILOGO = {
    OPERATIVO: ['Tutti i servizi funzionano', 'ok'],
    DEGRADATO: ['Alcuni servizi sono rallentati', 'attenzione'],
    GUASTO_PARZIALE: ['Alcuni servizi non sono disponibili', 'guasto'],
    INTERRUZIONE: ['I servizi non sono disponibili', 'guasto'],
    MANUTENZIONE: ['Manutenzione in corso', 'manutenzione'],
    RILEVAZIONE_SCADUTA: ['Stato non aggiornato', 'ignoto']
};
const MESSAGGI = {
    nonDisponibili: 'Dati sullo stato non disponibili in questo momento. Riprova tra qualche minuto.',
    ultimiDati: 'Nuovi dati non disponibili: restano visibili gli ultimi ricevuti.',
    scaduti: 'L’ultima rilevazione non è recente: lo stato mostrato potrebbe non essere aggiornato.'
};

/**
 * Formato in italiano nel fuso indicato. Gli orari italiani non portano il fuso, che la pagina dichiara una volta;
 * gli altri sì, perché chi legge può trovarsi altrove. Un fuso sconosciuto ricade su quello italiano.
 */
function formato(opzioni, fuso) {
    const conNome = fuso === FUSO_PREDEFINITO ? {} : { timeZoneName: 'short' };
    try {
        return new Intl.DateTimeFormat('it-IT', { ...opzioni, ...conNome, timeZone: fuso });
    } catch (causa) {
        if (fuso === FUSO_PREDEFINITO) throw causa;
        return formato(opzioni, FUSO_PREDEFINITO);
    }
}

const istante = valore => {
    const data = new Date(valore);
    return valore && !Number.isNaN(data.getTime()) ? data : null;
};

/** "5 dic 2026, 09:00" nell'ora italiana; negli altri fusi segue il nome del fuso. */
export function dataOra(valore, fuso = FUSO_PREDEFINITO) {
    const data = istante(valore);
    return data ? formato({ ...GIORNO, ...ORA }, fuso).format(data) : '';
}

/**
 * Finestra di una manutenzione con il suo fuso: "6 dic 2026, 22:00–23:30 (ora italiana)" nello stesso giorno, le due
 * date intere altrimenti. Negli altri fusi il nome del fuso segue l'orario.
 */
export function finestra(inizio, fine, fuso = FUSO_PREDEFINITO) {
    const zona = formato(GIORNO, fuso).resolvedOptions().timeZone;
    const testo = intervallo(istante(inizio), istante(fine), zona);
    return testo && zona === FUSO_PREDEFINITO ? `${testo} (ora italiana)` : testo;
}

function intervallo(da, a, zona) {
    if (!da || !a) return [da, a].filter(Boolean).map(data => dataOra(data, zona)).join(' – ');
    const senzaNome = opzioni => new Intl.DateTimeFormat('it-IT', { ...opzioni, timeZone: zona });
    const giorno = senzaNome(GIORNO);
    if (giorno.format(da) !== giorno.format(a)) return `${dataOra(da, zona)} – ${dataOra(a, zona)}`;
    return `${giorno.format(da)}, ${senzaNome(ORA).format(da)}–${formato(ORA, zona).format(a)}`;
}

function tempo(valore, fuso) {
    const nodo = el('time', dataOra(valore, fuso));
    nodo.dateTime = valore;
    return nodo;
}

/** La rilevazione è scaduta se lo dice il server o se il file ha superato la validità che il server stesso indica. */
export function rilevazioneScaduta(dati, adesso = Date.now()) {
    if (dati.riepilogo === 'RILEVAZIONE_SCADUTA') return true;
    const validoFinoA = Date.parse(dati.validoFinoA);
    return Number.isFinite(validoFinoA) && adesso > validoFinoA;
}

function schedaIncidente(incidente, dati) {
    return scheda(incidente.titolo, statoIncidente(incidente), fatti([
        ['Servizi', nomiServizi(dati.componenti, incidente.componenti)],
        ['Inizio', tempo(incidente.iniziatoIl)],
        ['Risolto', incidente.risoltoIl ? tempo(incidente.risoltoIl) : null]
    ]), cronologia(incidente.aggiornamenti, valore => tempo(valore)));
}

function schedaManutenzione(manutenzione, dati) {
    const fuso = manutenzione.fusoOrario || FUSO_PREDEFINITO;
    const quando = el('time', finestra(manutenzione.inizio, manutenzione.fine, fuso));
    quando.dateTime = manutenzione.inizio ?? '';
    const stato = manutenzione.ripristinataIl && manutenzione.stato === 'IN_CORSO'
        ? SERVIZIO.IN_MANUTENZIONE : statoDi(MANUTENZIONE, manutenzione.stato);
    return scheda(manutenzione.titolo, stato, fatti([
        ['Finestra', quando],
        ['Servizi', nomiServizi(dati.componenti, manutenzione.componenti)],
        ['Motivo', manutenzione.motivo]
    ]), cronologia(manutenzione.aggiornamenti, valore => tempo(valore, fuso)));
}

function fineDopoRiapertura(manutenzione) {
    return manutenzione.ripristinataIl && manutenzione.stato === 'IN_CORSO' ? Date.parse(manutenzione.fine) : NaN;
}

const piuRecenti = chiave => (a, b) => (Date.parse(b[chiave]) || 0) - (Date.parse(a[chiave]) || 0);

function rigaServizio(componente, dati, scaduta, date, adesso) {
    const voce = el('li', null, 'servizio');
    const testata = el('div', null, 'servizio-testata');
    const nome = el('div', null, 'servizio-nome');
    nome.append(el('strong', componente.nome));
    if (Date.parse(dati.ultimaRilevazione) - Date.parse(componente.rilevatoIl) > 2 * AGGIORNAMENTO_MS) {
        nome.append(el('span', `Rilevato: ${dataOra(componente.rilevatoIl)}`, 'meta'));
    }
    testata.append(nome, etichetta(scaduta ? SERVIZIO.SCONOSCIUTO : statoDi(SERVIZIO, componente.stato)));
    voce.append(testata, ...andamento(componente, date, dati, adesso));
    return voce;
}

/** Conserva i pulsanti durante gli aggiornamenti periodici, compreso quello che ha il focus. */
function aggiornaFiltri(pagina, componenti) {
    if (!pagina.filtri) return;
    if (!componenti.some(c => c.id === pagina.filtro)) pagina.filtro = '';
    const opzioni = [['', 'Tutti i servizi'], ...componenti.map(c => [c.id, c.nome])];
    const chiave = JSON.stringify(opzioni);
    if (pagina.chiaveFiltri !== chiave) {
        pagina.chiaveFiltri = chiave;
        pagina.filtri.replaceChildren(...opzioni.map(([id, testo]) => {
            const pulsante = el('button', testo);
            pulsante.type = 'button';
            pulsante.dataset.id = id;
            pulsante.addEventListener('click', () => {
                pagina.filtro = id;
                pagina.aggiornaVista();
            });
            return pulsante;
        }));
    }
    for (const pulsante of pagina.filtri.children) {
        pulsante.setAttribute('aria-pressed', String(pulsante.dataset.id === pagina.filtro));
    }
}

/** Divide un evento concluso per giorno di aggiornamento, includendo il giorno di chiusura anche senza una nota. */
function giorniEvento(evento, fine, costruisci, dati) {
    const gruppi = new Map();
    function giorno(quando) {
        const data = istante(quando);
        const chiave = data ? giornoItaliano.format(data) : '';
        if (!gruppi.has(chiave)) gruppi.set(chiave, { quando, chiave, aggiornamenti: [] });
        const gruppo = gruppi.get(chiave);
        if (Date.parse(quando) > Date.parse(gruppo.quando)) gruppo.quando = quando;
        return gruppo;
    }
    giorno(fine);
    for (const aggiornamento of evento.aggiornamenti ?? []) {
        giorno(aggiornamento.pubblicatoIl).aggiornamenti.push(aggiornamento);
    }
    return [...gruppi.values()].map(({ quando, chiave, aggiornamenti }) => ({
        quando, chiave, scheda: costruisci({ ...evento, aggiornamenti }, dati)
    }));
}

/** Testi per gli archivi che il servizio non è riuscito a leggere: l'elenco vuoto non vuol dire «nessuno». */
const NON_DISPONIBILI = Object.freeze({
    incidenti: 'Incidenti non disponibili in questo momento: non si può dire se ce ne siano in corso.',
    manutenzioni: 'Manutenzioni non disponibili in questo momento: non si può dire se ce ne siano in programma.',
    conclusi: {
        incidenti: 'Gli incidenti conclusi non sono disponibili in questo momento.',
        manutenzioni: 'Le manutenzioni concluse non sono disponibili in questo momento.',
        entrambi: 'Incidenti e manutenzioni conclusi non sono disponibili in questo momento.'
    }
});

/** Lo storico dice quale parte manca; se entrambe ci sono, nessuna nota. */
function notaConclusi(incidentiLetti, manutenzioniLette) {
    if (!incidentiLetti && !manutenzioniLette) return NON_DISPONIBILI.conclusi.entrambi;
    if (!incidentiLetti) return NON_DISPONIBILI.conclusi.incidenti;
    return manutenzioniLette ? '' : NON_DISPONIBILI.conclusi.manutenzioni;
}

function mostraEventi(pagina, dati, adesso) {
    const pertinente = evento => !pagina.filtro || !evento.componenti?.length || evento.componenti.includes(pagina.filtro);
    const incidenti = (dati.incidenti ?? []).filter(pertinente);
    const manutenzioni = (dati.manutenzioni ?? []).filter(pertinente)
        .map(m => fineDopoRiapertura(m) <= adesso ? { ...m, stato: 'CONCLUSA' } : m);
    // Un archivio illeggibile arriva come elenco vuoto con l'indicatore a false (#496).
    const incidentiLetti = dati.incidentiDisponibili !== false;
    const manutenzioniLette = dati.manutenzioniDisponibili !== false;
    riempi(pagina.incidenti, incidenti.filter(i => !i.risoltoIl).sort(piuRecenti('iniziatoIl')).map(i => schedaIncidente(i, dati)),
        incidentiLetti ? 'Nessun incidente in corso.' : NON_DISPONIBILI.incidenti);
    riempi(pagina.manutenzioni, manutenzioni.filter(m => m.stato !== 'CONCLUSA').sort((a, b) => Date.parse(a.inizio) - Date.parse(b.inizio))
        .map(m => schedaManutenzione(m, dati)), manutenzioniLette ? 'Nessuna manutenzione programmata.' : NON_DISPONIBILI.manutenzioni);
    const eventi = [
        ...incidenti.filter(i => i.risoltoIl).flatMap(i => giorniEvento(i, i.risoltoIl, schedaIncidente, dati)),
        ...manutenzioni.filter(m => m.stato === 'CONCLUSA').flatMap(m => giorniEvento(m, m.fine, schedaManutenzione, dati))
    ].sort(piuRecenti('quando'));
    const gruppi = raggruppaPerGiorno(eventi);
    const nota = notaConclusi(incidentiLetti, manutenzioniLette);
    if (!nota) {
        riempi(pagina.storico, gruppi, 'Nessun incidente o manutenzione conclusi di recente.');
        return;
    }
    pagina.storico.replaceChildren(...gruppi, el('p', nota, 'vuoto'));
}

/** Un gruppo per giorno italiano, con la data in testa, nell'ordine degli eventi. */
function raggruppaPerGiorno(eventi) {
    const gruppi = new Map();
    for (const { quando, chiave, scheda: nodo } of eventi) {
        if (!gruppi.has(chiave)) {
            const gruppo = el('div');
            const data = chiave ? formato(GIORNO, FUSO_PREDEFINITO).format(Date.parse(quando)) : 'Data non disponibile';
            gruppo.append(el('p', data, 'data-storico'));
            gruppi.set(chiave, gruppo);
        }
        gruppi.get(chiave).append(nodo);
    }
    return [...gruppi.values()];
}

/** Disegna la pagina dai dati pubblici. Il filtro riguarda servizi ed eventi, il riepilogo è sempre globale. */
export function disegna(pagina, dati, adesso = Date.now()) {
    const scaduta = rilevazioneScaduta(dati, adesso);
    const componenti = dati.componenti ?? [];
    aggiornaFiltri(pagina, componenti);
    const [testo, tono] = statoRiepilogo(dati, scaduta, adesso);
    mostraRiepilogo(pagina, pagina.filtro ? `Stato complessivo · ${testo}` : testo, tono);
    pagina.riepilogoOrario.replaceChildren(...(dati.ultimaRilevazione ? ['Ultima rilevazione: ', tempo(dati.ultimaRilevazione), ` (ora italiana). ${AGGIORNAMENTO}`] : [AGGIORNAMENTO]));
    mostraAvviso(pagina, scaduta ? MESSAGGI.scaduti : '');

    const attivo = document.activeElement;
    const aperto = pagina.giornoAperto?.barra;
    chiudiGiorno(pagina);
    const date = calendario(adesso);
    pagina.disponibilita = { dati, adesso, date };
    pagina.servizi.replaceChildren(...componenti.filter(c => !pagina.filtro || c.id === pagina.filtro)
        .map(c => rigaServizio(c, dati, scaduta, date, adesso)));
    ripristinaSelezione(pagina, attivo, aperto);
    mostraEventi(pagina, dati, adesso);
    for (const sezione of pagina.sezioni ?? []) sezione.hidden = false;
}

function statoRiepilogo(dati, scaduta, adesso) {
    if (scaduta) return RIEPILOGO.RILEVAZIONE_SCADUTA;
    // Il margine cambia solo il riepilogo operativo. I guasti rilevati e gli incidenti aperti hanno precedenza.
    if (dati.riepilogo === 'OPERATIVO' && dati.incidentiDisponibili !== false
        && !(dati.incidenti ?? []).some(i => !i.risoltoIl)
        && (dati.manutenzioni ?? []).some(m => fineDopoRiapertura(m) > adesso)) return SERVIZIO.IN_MANUTENZIONE;
    return statoDi(RIEPILOGO, dati.riepilogo);
}

function mostraRiepilogo(pagina, testo, tono) {
    pagina.riepilogo.dataset.stato = tono;
    pagina.riepilogoSegno?.setAttribute('href', `#segno-${tono}`);
    pagina.riepilogoTesto.textContent = testo;
}

function mostraAvviso(pagina, testo) {
    pagina.avviso.textContent = testo;
    pagina.avviso.hidden = !testo;
}

function nonDisponibili(pagina, giaMostrati) {
    if (giaMostrati) {
        mostraAvviso(pagina, MESSAGGI.ultimiDati);
        return;
    }
    mostraRiepilogo(pagina, 'Stato non disponibile', 'ignoto');
    mostraAvviso(pagina, MESSAGGI.nonDisponibili);
}

export function avviaPagina(documento = document) {
    const parte = nome => documento.querySelector(`[data-${nome}]`);
    const pagina = {
        riepilogo: parte('riepilogo'), riepilogoSegno: parte('riepilogo-segno'), riepilogoTesto: parte('riepilogo-testo'),
        riepilogoOrario: parte('riepilogo-orario'),
        filtri: parte('filtri'), sezioni: documento.querySelectorAll?.('[data-con-dati]'),
        avviso: parte('avviso'), servizi: parte('servizi'), incidenti: parte('incidenti'),
        manutenzioni: parte('manutenzioni'), storico: parte('storico')
    };
    collegaGiorni(pagina, documento);
    const { sorgente = 'stato.json', accesso } = documento.body.dataset;
    if (accesso) parte('link-accesso').href = accesso;
    let ultimiDati;
    let inCaricamento = false;
    let letturaFallita = false;
    let timerMonitoraggio;
    pagina.aggiornaVista = () => {
        if (ultimiDati) {
            const adesso = Date.now();
            disegna(pagina, ultimiDati, adesso);
            clearTimeout(timerMonitoraggio);
            const fine = Math.min(...(ultimiDati.manutenzioni ?? [])
                .map(fineDopoRiapertura).filter(ora => ora > adesso));
            if (Number.isFinite(fine)) timerMonitoraggio = setTimeout(pagina.aggiornaVista, fine - adesso);
        }
        if (letturaFallita) nonDisponibili(pagina, Boolean(ultimiDati));
    };

    async function carica() {
        if (inCaricamento) return;
        inCaricamento = true;
        try {
            const risposta = await fetch(sorgente, { cache: 'no-store', headers: { Accept: 'application/json' } });
            if (!risposta.ok) throw new Error(String(risposta.status));
            const dati = await risposta.json();
            if (!dati || typeof dati.riepilogo !== 'string' || !Array.isArray(dati.componenti)) throw new Error('formato');
            ultimiDati = dati;
            letturaFallita = false;
        } catch {
            letturaFallita = true;
        } finally {
            inCaricamento = false;
            pagina.aggiornaVista();
            pagina.riepilogo.setAttribute('aria-busy', 'false');
        }
    }

    setInterval(() => { if (!documento.hidden) void carica(); }, AGGIORNAMENTO_MS);
    documento.addEventListener('visibilitychange', () => { if (!documento.hidden) void carica(); });
    return carica();
}

if (typeof document !== 'undefined' && document.body?.dataset?.sorgente) void avviaPagina();
