/**
 * Pagina pubblica sullo stato dei servizi (#299, #302, #305, #308). Legge il file dei dati pubblici indicato da
 * data-sorgente e mostra riepilogo, servizi, incidenti e manutenzioni. Stati, soglie e scadenze li decide il server:
 * qui si rappresentano con testo e segno, leggibili anche senza distinguere i colori. Nessuna dipendenza dal resto
 * dell'applicazione, così la pagina resta consultabile anche quando PICUS non risponde.
 */
const AGGIORNAMENTO_MS = 60_000;
const AGGIORNAMENTO = 'La pagina si aggiorna ogni minuto.';
const FUSO_PREDEFINITO = 'Europe/Rome';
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
const SERVIZIO = {
    OPERATIVO: ['Operativo', 'ok'],
    DEGRADATO: ['Rallentato', 'attenzione'],
    NON_DISPONIBILE: ['Non disponibile', 'guasto'],
    IN_MANUTENZIONE: ['In manutenzione', 'manutenzione'],
    SCONOSCIUTO: ['Stato non rilevato', 'ignoto']
};
const IMPATTO = {
    MINORE: ['Impatto minore', 'attenzione'],
    RILEVANTE: ['Impatto rilevante', 'attenzione'],
    CRITICO: ['Impatto critico', 'guasto']
};
const MANUTENZIONE = {
    PROGRAMMATA: ['Programmata', 'programmata'],
    IN_CORSO: ['In corso', 'manutenzione'],
    CONCLUSA: ['Conclusa', 'ok']
};
const MESSAGGI = {
    nonDisponibili: 'Dati sullo stato non disponibili in questo momento. Riprova tra qualche minuto.',
    ultimiDati: 'Nuovi dati non disponibili: restano visibili gli ultimi ricevuti.',
    scaduti: 'L’ultima rilevazione non è recente: lo stato mostrato potrebbe non essere aggiornato.'
};

const el = (tag, testo, classe) => {
    const nodo = document.createElement(tag);
    if (testo != null) nodo.textContent = String(testo);
    if (classe) nodo.className = classe;
    return nodo;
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

const SVG = 'http://www.w3.org/2000/svg';

/** Segno grafico dello stato, dai simboli della pagina: la forma cambia insieme al tono. */
function segno(tono) {
    const svg = document.createElementNS(SVG, 'svg');
    svg.setAttribute('class', 'segno');
    svg.setAttribute('aria-hidden', 'true');
    svg.setAttribute('focusable', 'false');
    const uso = document.createElementNS(SVG, 'use');
    uso.setAttribute('href', `#segno-${tono}`);
    svg.append(uso);
    return svg;
}

/** Etichetta di stato: segno e testo insieme, il colore è solo un rinforzo. */
function etichetta([testo, tono]) {
    const nodo = el('span', null, 'etichetta');
    nodo.dataset.tono = tono;
    nodo.append(segno(tono), el('span', testo));
    return nodo;
}

const statoDi = (mappa, valore) => mappa[valore] ?? [valore ?? 'Stato non rilevato', 'ignoto'];

/** La rilevazione è scaduta se lo dice il server o se il file ha superato la validità che il server stesso indica. */
export function rilevazioneScaduta(dati, adesso = Date.now()) {
    if (dati.riepilogo === 'RILEVAZIONE_SCADUTA') return true;
    const validoFinoA = Date.parse(dati.validoFinoA);
    return Number.isFinite(validoFinoA) && adesso > validoFinoA;
}

function nomiServizi(dati, ids) {
    const nomi = new Map((dati.componenti ?? []).map(componente => [componente.id, componente.nome]));
    return (ids ?? []).map(id => nomi.get(id) ?? id).join(', ');
}

function cronologia(aggiornamenti, fuso) {
    const elenco = el('ol', null, 'cronologia');
    const ordinati = [...(aggiornamenti ?? [])].sort((a, b) => Date.parse(b.pubblicatoIl) - Date.parse(a.pubblicatoIl));
    elenco.append(...ordinati.map(aggiornamento => {
        const voce = el('li');
        voce.append(tempo(aggiornamento.pubblicatoIl, fuso), el('p', aggiornamento.testo));
        return voce;
    }));
    return elenco;
}

function fatti(coppie) {
    const lista = el('dl', null, 'fatti');
    for (const [termine, valore] of coppie) {
        if (valore == null || valore === '') continue;
        const coppia = el('div');
        const descrizione = el('dd');
        descrizione.append(valore);
        coppia.append(el('dt', termine), descrizione);
        lista.append(coppia);
    }
    return lista;
}

function schedaIncidente(incidente, dati) {
    const scheda = el('article', null, 'scheda');
    const testata = el('header', null, 'scheda-testata');
    const risolto = Boolean(incidente.risoltoIl);
    testata.append(el('h3', incidente.titolo), etichetta(risolto ? ['Risolto', 'ok'] : IMPATTO[incidente.impatto] ?? ['In corso', 'guasto']));
    scheda.append(testata, fatti([
        ['Servizi', nomiServizi(dati, incidente.componenti)],
        ['Inizio', tempo(incidente.iniziatoIl)],
        ['Risolto', risolto ? tempo(incidente.risoltoIl) : null],
        ['Durata tra le rilevazioni', durata(incidente.iniziatoIl, incidente.risoltoIl ?? dati.ultimaRilevazione)]
    ]), cronologia(incidente.aggiornamenti));
    return scheda;
}

function durata(inizio, fine) {
    const secondi = Math.floor((Date.parse(fine) - Date.parse(inizio)) / 1000);
    if (!Number.isFinite(secondi) || secondi < 0) return null;
    if (secondi < 60) return secondi + ' s';
    const minuti = Math.floor(secondi / 60);
    if (minuti < 60) return minuti + ' min';
    return Math.floor(minuti / 60) + ' h ' + (minuti % 60) + ' min';
}

function schedaManutenzione(manutenzione, dati) {
    const fuso = manutenzione.fusoOrario || FUSO_PREDEFINITO;
    const scheda = el('article', null, 'scheda');
    const testata = el('header', null, 'scheda-testata');
    testata.append(el('h3', manutenzione.titolo), etichetta(statoDi(MANUTENZIONE, manutenzione.stato)));
    const quando = el('time', finestra(manutenzione.inizio, manutenzione.fine, fuso));
    quando.dateTime = manutenzione.inizio ?? '';
    scheda.append(testata, fatti([
        ['Finestra', quando],
        ['Servizi', nomiServizi(dati, manutenzione.componenti)],
        ['Motivo', manutenzione.motivo]
    ]), cronologia(manutenzione.aggiornamenti, fuso));
    return scheda;
}

function riempi(contenitore, schede, vuoto) {
    contenitore.replaceChildren(...(schede.length ? schede : [el('p', vuoto, 'vuoto')]));
}

const piuRecenti = chiave => (a, b) => (Date.parse(b[chiave]) || 0) - (Date.parse(a[chiave]) || 0);

const NUMERO_GIORNI = 90;
const giornoItaliano = new Intl.DateTimeFormat('sv-SE', {
    timeZone: FUSO_PREDEFINITO, year: 'numeric', month: '2-digit', day: '2-digit'
});
const etichettaData = new Intl.DateTimeFormat('it-IT', { ...GIORNO, timeZone: 'UTC' });

/** Le chiavi sono giorni civili italiani. L'aritmetica sui giorni UTC evita salti ai cambi dell'ora. */
function calendario(adesso) {
    const oggi = Date.parse(giornoItaliano.format(adesso) + 'T00:00:00Z');
    return Array.from({ length: NUMERO_GIORNI }, (_, i) => {
        const data = new Date(oggi - (NUMERO_GIORNI - 1 - i) * 86_400_000);
        return { chiave: data.toISOString().slice(0, 10), testo: etichettaData.format(data) };
    });
}

/** Un solo controllo nativo per riga rende tutti i giorni esplorabili con touch, mouse e tastiera. */
function andamento(componente, date) {
    const grafico = el('div', null, 'andamento');
    const barre = el('div', null, 'giorni');
    barre.setAttribute('aria-hidden', 'true');
    const rilevazione = istante(componente.rilevatoIl);
    const giornoCampione = rilevazione && giornoItaliano.format(rilevazione);
    const descrizioni = date.map(giorno => {
        const stato = componente.giorni?.[giorno.chiave] ?? (giorno.chiave === giornoCampione ? componente.stato : null);
        const [testo, tono] = stato ? statoDi(SERVIZIO, stato) : ['Nessun dato', 'ignoto'];
        const barra = el('span', null, 'giorno');
        barra.dataset.tono = tono;
        barre.append(barra);
        return giorno.testo + ' · ' + testo;
    });
    const cursore = el('input');
    cursore.type = 'range';
    cursore.min = 0;
    cursore.max = date.length - 1;
    cursore.value = cursore.max;
    cursore.dataset.servizio = componente.id;
    cursore.setAttribute('aria-label', 'Disponibilità giornaliera · ' + componente.nome);
    const scala = el('div', null, 'scala');
    const dettaglio = el('span', null, 'dettaglio');
    scala.append(el('span', '90 giorni'), dettaglio, el('span', 'Oggi'));

    let evidenziata;
    function mostra(indice) {
        evidenziata?.classList.remove('selezionato');
        evidenziata = barre.children[indice];
        evidenziata?.classList.add('selezionato');
        dettaglio.textContent = descrizioni[indice] ?? '';
    }
    function seleziona() {
        cursore.setAttribute('aria-valuetext', descrizioni[cursore.value]);
        mostra(Number(cursore.value));
    }
    cursore.setAttribute('aria-valuetext', descrizioni[cursore.value]);
    cursore.addEventListener('focus', seleziona);
    cursore.addEventListener('input', seleziona);
    cursore.addEventListener('blur', () => mostra(-1));
    cursore.addEventListener('pointermove', evento => {
        if (evento.pointerType !== 'mouse') return;
        const area = grafico.getBoundingClientRect();
        const indice = Math.floor((evento.clientX - area.left) * date.length / area.width);
        mostra(Math.min(date.length - 1, Math.max(0, indice)));
    });
    cursore.addEventListener('pointerleave', () => mostra(document.activeElement === cursore ? Number(cursore.value) : -1));
    grafico.append(barre, cursore);
    return [grafico, scala];
}

function rigaServizio(componente, dati, scaduta, date) {
    const voce = el('li', null, 'servizio');
    const testata = el('div', null, 'servizio-testata');
    const nome = el('div', null, 'servizio-nome');
    nome.append(el('strong', componente.nome));
    if (componente.rilevatoIl && dataOra(componente.rilevatoIl) !== dataOra(dati.ultimaRilevazione)) {
        nome.append(el('span', `Rilevato: ${dataOra(componente.rilevatoIl)}`, 'meta'));
    }
    testata.append(nome, etichetta(scaduta ? SERVIZIO.SCONOSCIUTO : statoDi(SERVIZIO, componente.stato)));
    voce.append(testata, ...andamento(componente, date));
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
function giorniEvento(evento, fine, scheda, dati) {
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
        quando, chiave, scheda: scheda({ ...evento, aggiornamenti }, dati)
    }));
}

function mostraEventi(pagina, dati) {
    const pertinente = evento => !pagina.filtro || !evento.componenti?.length || evento.componenti.includes(pagina.filtro);
    const incidenti = (dati.incidenti ?? []).filter(pertinente);
    const manutenzioni = (dati.manutenzioni ?? []).filter(pertinente);
    riempi(pagina.incidenti, incidenti.filter(i => !i.risoltoIl).sort(piuRecenti('iniziatoIl')).map(i => schedaIncidente(i, dati)),
        'Nessun incidente in corso.');
    riempi(pagina.manutenzioni, manutenzioni.filter(m => m.stato !== 'CONCLUSA').sort((a, b) => Date.parse(a.inizio) - Date.parse(b.inizio))
        .map(m => schedaManutenzione(m, dati)), 'Nessuna manutenzione programmata.');
    const eventi = [
        ...incidenti.filter(i => i.risoltoIl).flatMap(i => giorniEvento(i, i.risoltoIl, schedaIncidente, dati)),
        ...manutenzioni.filter(m => m.stato === 'CONCLUSA').flatMap(m => giorniEvento(m, m.fine, schedaManutenzione, dati))
    ].sort(piuRecenti('quando'));
    const gruppi = new Map();
    for (const { quando, chiave, scheda } of eventi) {
        if (!gruppi.has(chiave)) {
            const gruppo = el('div');
            gruppo.append(el('p', chiave ? formato(GIORNO, FUSO_PREDEFINITO).format(Date.parse(quando)) : 'Data non disponibile', 'data-storico'));
            gruppi.set(chiave, gruppo);
        }
        gruppi.get(chiave).append(scheda);
    }
    riempi(pagina.storico, [...gruppi.values()], 'Nessun incidente o manutenzione conclusi di recente.');
}

/** Disegna la pagina dai dati pubblici. Il filtro riguarda servizi ed eventi, il riepilogo è sempre globale. */
export function disegna(pagina, dati, adesso = Date.now()) {
    const scaduta = rilevazioneScaduta(dati, adesso);
    const componenti = dati.componenti ?? [];
    aggiornaFiltri(pagina, componenti);
    const [testo, tono] = scaduta ? RIEPILOGO.RILEVAZIONE_SCADUTA : statoDi(RIEPILOGO, dati.riepilogo);
    mostraRiepilogo(pagina, pagina.filtro ? `Stato complessivo · ${testo}` : testo, tono);
    pagina.riepilogoOrario.replaceChildren(...(dati.ultimaRilevazione ? ['Ultima rilevazione: ', tempo(dati.ultimaRilevazione), ` (ora italiana). ${AGGIORNAMENTO}`] : [AGGIORNAMENTO]));
    mostraAvviso(pagina, scaduta ? MESSAGGI.scaduti : '');

    const attivo = document.activeElement;
    const date = calendario(adesso);
    pagina.servizi.replaceChildren(...componenti.filter(c => !pagina.filtro || c.id === pagina.filtro)
        .map(c => rigaServizio(c, dati, scaduta, date)));
    if (attivo?.dataset.servizio) {
        const cursore = [...pagina.servizi.querySelectorAll('input')].find(input => input.dataset.servizio === attivo.dataset.servizio);
        if (cursore) {
            cursore.value = attivo.value;
            cursore.focus({ preventScroll: true });
        }
    }
    mostraEventi(pagina, dati);
    for (const sezione of pagina.sezioni ?? []) sezione.hidden = false;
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
    const { sorgente = 'stato.json', accesso } = documento.body.dataset;
    if (accesso) parte('link-accesso').href = accesso;
    let ultimiDati;
    let inCaricamento = false;
    let letturaFallita = false;
    pagina.aggiornaVista = () => {
        if (ultimiDati) disegna(pagina, ultimiDati);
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
