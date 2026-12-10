/**
 * #295 · Ciò che vede l'utente nella pagina di stato per ciascuno stato di stato.json: etichetta testuale di ogni
 * servizio (non solo colore), riepilogo, orario dell'ultima rilevazione e «Stato non aggiornato» con rilevazione
 * scaduta o mancante. I dati seguono il contratto di docs/pagina-stato-servizi.md con i servizi di
 * application.yml (picus, rendicontazione, oscuratore). Gli ultimi due casi avviano la pagina sul markup reale di
 * index.html. Le frasi del riepilogo sono libere: si verificano il tipo di stato esposto dalla pagina e, dove la storia
 * lo chiede, la funzione nominata. Fa eccezione «Stato non aggiornato», testo prescritto dal CA-4.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { NodoFinto } from '../../../../src/test/js/supporto/dom-finto.mjs';
import { avviaPagina, disegna } from '../../main/resources/static/stato/stato.js';

const RILEVAZIONE = '2026-12-05T08:00:00Z';
const VALIDO_FINO_A = '2026-12-05T08:05:00Z';
const ADESSO = Date.parse('2026-12-05T08:01:00Z');
/** Decisione sulla #295 (CapHello, 13:38), applicata dalla #469: nome pubblico dell'id stabile oscuratore. */
const NOME_OSCURAMENTO = 'Oscuramento dati personali';
const NOMI = { picus: 'PICUS', rendicontazione: 'Rendicontazione', oscuratore: NOME_OSCURAMENTO };
const TRE_OPERATIVI = { picus: 'OPERATIVO', rendicontazione: 'OPERATIVO', oscuratore: 'OPERATIVO' };

/** stato.json come lo produce il servizio dopo una rilevazione: stessi orari per i servizi dello stesso ciclo. */
function dati(riepilogo, stati, { ultimaRilevazione = RILEVAZIONE, validoFinoA = VALIDO_FINO_A, rilevatoIl = {} } = {}) {
    return {
        riepilogo, ultimaRilevazione, validoFinoA,
        componenti: Object.entries(stati).map(([id, stato]) => ({
            id, nome: NOMI[id], stato,
            rilevatoIl: id in rilevatoIl ? rilevatoIl[id] : ultimaRilevazione
        })),
        incidenti: [], incidentiDisponibili: true, manutenzioni: [], manutenzioniDisponibili: true
    };
}

function pagina() {
    const nodi = Object.fromEntries(['riepilogo', 'riepilogoSegno', 'riepilogoTesto', 'riepilogoOrario', 'avviso',
        'servizi', 'incidenti', 'manutenzioni', 'storico'].map(nome => [nome, new NodoFinto('div')]));
    nodi.avviso.hidden = true;
    return nodi;
}

function conDocumento(t) {
    const originale = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', {
        configurable: true, writable: true,
        value: { createElement: tag => new NodoFinto(tag), createElementNS: (_, tag) => new NodoFinto(tag) }
    });
    t.after(() => {
        if (originale) Object.defineProperty(globalThis, 'document', originale);
        else delete globalThis.document;
    });
}

/** Per ogni riga di servizio: nome, testo dell'etichetta, simbolo e tono. */
function righe(p) {
    return p.servizi.children.map(riga => {
        const etichetta = riga.querySelector('.etichetta');
        return {
            nome: riga.querySelector('strong').textContent,
            testo: etichetta.querySelector('span').textContent,
            segno: etichetta.querySelector('use').getAttribute('href'),
            tono: etichetta.dataset.tono
        };
    });
}

const testi = p => Object.fromEntries(righe(p).map(r => [r.nome, r.testo]));

/** Riepilogo disegnato per uno stato, per confrontare i tipi senza fissarne le frasi. */
function riepilogoPer(riepilogo, stati) {
    const p = pagina();
    disegna(p, dati(riepilogo, stati), ADESSO);
    return { testo: p.riepilogoTesto.textContent, tono: p.riepilogo.dataset.stato, segno: p.riepilogoSegno.getAttribute('href') };
}
const INTERRUZIONE = () => riepilogoPer('INTERRUZIONE', { ...TRE_OPERATIVI, picus: 'NON_DISPONIBILE' });
const GUASTO_PARZIALE = () => riepilogoPer('GUASTO_PARZIALE', { ...TRE_OPERATIVI, rendicontazione: 'NON_DISPONIBILE' });

/**
 * Tipo «guasto parziale» del riepilogo, a formulazione libera: tono di guasto esposto dalla pagina, un testo presente
 * e diverso da quello dell'interruzione generale.
 */
function verificaGuastoParziale(riepilogo, testo) {
    assert.equal(riepilogo.dataset.stato, 'guasto', 'il riepilogo segnala un guasto');
    assert.ok(testo.textContent.trim().length > 0, 'il riepilogo ha un testo');
    assert.notEqual(testo.textContent, INTERRUZIONE().testo, 'il guasto parziale non si legge come interruzione generale');
}

// Orari letti dai nodi che li espongono (decisione 2 sulla #295)

const ORA_ITALIANA = new Intl.DateTimeFormat('it-IT', { timeZone: 'Europe/Rome', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' });
const oraItaliana = istante => ORA_ITALIANA.format(new Date(istante));

/** Testo del solo nodo, senza quello dei figli: textContent unirebbe i nodi adiacenti. */
function testoProprio(nodo) {
    const tutto = nodo.textContent ?? '';
    const figli = (nodo.children ?? []).map(figlio => figlio.textContent ?? '').join('');
    return tutto.slice(0, tutto.length - figli.length);
}

/**
 * Orari hh:mm esposti sotto una radice, ciascuno con il nodo che lo espone: il valore di un <time> con data e ora,
 * altrimenti gli orari scritti nel testo proprio di un singolo nodo. Nessuna concatenazione dei fratelli.
 */
function nodiConOrario(radice) {
    const trovati = [];
    const visita = nodo => {
        if (nodo.tagName === 'TIME') {
            const valore = nodo.dateTime || nodo.getAttribute?.('datetime');
            if (valore && valore.includes('T') && !Number.isNaN(Date.parse(valore))) {
                trovati.push({ nodo, orario: oraItaliana(valore) });
                return;
            }
        }
        for (const [, ore, minuti] of testoProprio(nodo).matchAll(/(?<!\d)(\d{1,2}):(\d{2})(?!\d)/g)) {
            trovati.push({ nodo, orario: `${ore.padStart(2, '0')}:${minuti}` });
        }
        for (const figlio of nodo.children ?? []) visita(figlio);
    };
    if (radice) visita(radice);
    return trovati;
}
const orari = radice => nodiConOrario(radice).map(({ orario }) => orario);
const radici = p => Object.values(p).filter(nodo => nodo instanceof NodoFinto);
const orariPagina = p => radici(p).flatMap(orari);
/** La pagina mostra, in qualunque nodo, l'ora dell'istante indicato. */
const orarioMostrato = (p, istante) => orariPagina(p).includes(oraItaliana(istante));

/** Frasi con cui un'indicazione comune dice di valere per tutti i servizi. */
const PER_TUTTI = /\btutti\b|\bogni servizio\b|\bciascun servizio\b/i;
/** Attributi con cui il markup associa un elemento a un altro che lo descrive o lo etichetta. */
const RIFERIMENTI_ARIA = ['aria-describedby', 'aria-labelledby', 'aria-details'];

const righeServizi = p => p.servizi.children.filter(figlio => Object.values(NOMI).some(nome => figlio.textContent.includes(nome)));

/** Riga di un servizio: il solo elemento dell'elenco che ne contiene il nome, senza dipendere dalle classi della pagina. */
function rigaDi(p, nome) {
    const trovate = p.servizi.children.filter(figlio => figlio.textContent.includes(nome));
    assert.equal(trovate.length, 1, `una sola riga dell'elenco per ${nome}`);
    return trovate[0];
}

/** Elemento che fa da contesto a un orario fuori dalle righe: la parte della pagina o il figlio dell'elenco che lo contiene. */
function contesto(p, nodo) {
    let corrente = nodo;
    while (corrente.parentElement && corrente.parentElement !== p.servizi) corrente = corrente.parentElement;
    return corrente === p.servizi ? testoProprio(p.servizi) : corrente.textContent;
}

/**
 * Decisione 2 sulla #295, forma libera. L'orario di un servizio è attribuibile se un nodo che espone quell'orario:
 * 1. sta nella riga del servizio;
 * 2. sta fuori dalle righe, in un'indicazione comune che nomina il servizio o dice che vale per tutti;
 * 3. è (o sta in) un elemento a cui la riga, un suo elemento o l'elenco rimanda con aria-describedby, aria-labelledby
 *    o aria-details.
 * Nel markup di index.html l'orario comune è un <p data-riepilogo-orario> nel riepilogo, senza id né riferimenti
 * dall'elenco: oggi nessuna delle tre forme vale per i servizi senza un orario proprio nella riga.
 */
function orarioAttribuibile(p, nome, orario) {
    const riga = rigaDi(p, nome);
    if (orari(riga).includes(orario)) return true;

    const righeTutte = righeServizi(p);
    const conOrario = radici(p).flatMap(nodiConOrario).filter(trovato => trovato.orario === orario);
    const fuoriDalleRighe = conOrario.filter(({ nodo }) => !righeTutte.some(r => r.contains(nodo)));
    if (fuoriDalleRighe.some(({ nodo }) => {
        const testo = contesto(p, nodo);
        return testo.includes(nome) || PER_TUTTI.test(testo);
    })) return true;

    const antenati = [];
    for (let nodo = riga.parentElement; nodo; nodo = nodo.parentElement) antenati.push(nodo);
    const ids = [riga, ...riga.discendenti(), ...antenati, p.servizi]
        .flatMap(nodo => RIFERIMENTI_ARIA.map(attributo => nodo.getAttribute?.(attributo)))
        .filter(Boolean).flatMap(valore => valore.split(/\s+/));
    const riferiti = radici(p).flatMap(radice => [radice, ...radice.discendenti()]).filter(nodo => nodo.id && ids.includes(nodo.id));
    return conOrario.some(({ nodo }) => riferiti.some(riferito => riferito === nodo || riferito.contains(nodo)));
}

function verificaOrari(p, attesi) {
    for (const [nome, atteso] of Object.entries(attesi)) {
        assert.ok(orarioAttribuibile(p, nome, atteso),
            `${nome}: orario ${atteso} non attribuibile. Orari nella riga: [${orari(rigaDi(p, nome)).join(', ')}], `
            + `indicazione comune: «${p.riepilogoOrario.textContent}»`);
    }
}

const TUTTI_ALLE_09 = { PICUS: '09:00', Rendicontazione: '09:00', [NOME_OSCURAMENTO]: '09:00' };

/** Pagina finta per verificare l'oracolo: righe con nome e stato, senza orario, e un orario comune da comporre. */
function paginaFinta(orarioComune) {
    const p = pagina();
    for (const nome of Object.values(NOMI)) {
        const riga = new NodoFinto('li');
        const nomeServizio = new NodoFinto('strong');
        nomeServizio.textContent = nome;
        riga.append(nomeServizio, 'Operativo');
        p.servizi.append(riga);
    }
    p.riepilogoOrario.textContent = orarioComune;
    return p;
}

/**
 * Pagina finta con il markup delle righe reali: testata con nome, orario e stato in elementi adiacenti, senza spazi
 * fra loro, così textContent della riga è per esempio «Oscuramento dati personaliRilevato: 08:59Operativo».
 */
function paginaConOrariPerRiga(orariPerServizio, { conTime }) {
    const p = pagina();
    for (const [nome, [istante, orario]] of Object.entries(orariPerServizio)) {
        const riga = new NodoFinto('li', { classe: 'servizio' });
        const testata = new NodoFinto('div', { classe: 'servizio-testata' });
        const nomeServizio = new NodoFinto('div', { classe: 'servizio-nome' });
        const forte = new NodoFinto('strong');
        forte.textContent = nome;
        const quando = new NodoFinto(conTime ? 'time' : 'span', { classe: 'meta' });
        quando.textContent = `Rilevato: 5 dic 2026, ${orario}`;
        if (conTime) quando.dateTime = istante;
        nomeServizio.append(forte, quando);
        const etichetta = new NodoFinto('span', { classe: 'etichetta' });
        const stato = new NodoFinto('span');
        stato.textContent = 'Operativo';
        etichetta.append(stato);
        testata.append(nomeServizio, etichetta);
        riga.append(testata);
        p.servizi.append(riga);
    }
    p.riepilogoOrario.textContent = 'Ultima rilevazione: 5 dic 2026, 09:00 (ora italiana). La pagina si aggiorna ogni minuto.';
    return p;
}

const ORARI_PER_RIGA = {
    PICUS: ['2026-12-05T08:00:00Z', '09:00'],
    Rendicontazione: ['2026-12-05T08:00:00Z', '09:00'],
    [NOME_OSCURAMENTO]: ['2026-12-05T07:59:00Z', '08:59']
};

for (const conTime of [true, false]) {
    test(`CA-01 · oracolo degli orari: accetta orari per riga con nome, orario e stato adiacenti (${conTime ? 'time[datetime]' : 'testo'})`, () => {
        const p = paginaConOrariPerRiga(ORARI_PER_RIGA, { conTime });
        assert.match(rigaDi(p, NOME_OSCURAMENTO).textContent, /08:59Operativo/, 'i nodi adiacenti si toccano come nel markup reale');
        verificaOrari(p, { PICUS: '09:00', Rendicontazione: '09:00', [NOME_OSCURAMENTO]: '08:59' });
        assert.equal(orarioAttribuibile(p, 'PICUS', '08:59'), false, 'le 08:59 di un\'altra riga non valgono per PICUS');
    });
}

test('CA-01 · oracolo degli orari: accetta un testo comune che nomina tutti i servizi', () => {
    const p = paginaFinta(`Ultima rilevazione alle 09:00 per PICUS, Rendicontazione e ${NOME_OSCURAMENTO}.`);
    verificaOrari(p, TUTTI_ALLE_09);
});

test('CA-01 · oracolo degli orari: accetta un testo comune che dice di valere per tutti i servizi', () => {
    verificaOrari(paginaFinta('Tutti i servizi sono stati verificati alle 09:00.'), TUTTI_ALLE_09);
});

test('CA-01 · oracolo degli orari: accetta un\'associazione nel markup (aria-labelledby dell\'elenco)', () => {
    const p = paginaFinta('Ultima rilevazione: 09:00');
    p.riepilogoOrario.id = 'orario-comune';
    p.servizi.setAttribute('aria-labelledby', 'orario-comune');
    verificaOrari(p, TUTTI_ALLE_09);
});

test('CA-01 · oracolo degli orari: rifiuta un orario globale che non nomina i servizi e non è associato (come main)', () => {
    const p = paginaFinta('Ultima rilevazione: 5 dic 2026, 09:00 (ora italiana). La pagina si aggiorna ogni minuto.');
    for (const nome of Object.values(NOMI)) assert.equal(orarioAttribuibile(p, nome, '09:00'), false, nome);
    p.riepilogoOrario.id = 'orario-comune';
    p.servizi.setAttribute('aria-describedby', 'altro-elemento');
    assert.equal(orarioAttribuibile(p, 'PICUS', '09:00'), false, 'un riferimento a un altro elemento non basta');
});

// CA-1

test('CA-01 · servizi operativi: etichetta testuale per ciascuno e orario dell\'ultima rilevazione', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, dati('OPERATIVO', TRE_OPERATIVI), ADESSO);

    assert.equal(p.riepilogo.dataset.stato, 'ok');
    assert.equal(p.riepilogoSegno.getAttribute('href'), '#segno-ok');
    assert.ok(p.riepilogoTesto.textContent.trim().length > 0, 'il riepilogo ha un testo');
    assert.ok(orarioMostrato(p, RILEVAZIONE), 'la pagina mostra l\'ora dell\'ultima rilevazione');
    assert.equal(p.avviso.hidden, true);
    assert.deepEqual(righe(p).map(({ nome, testo, segno }) => [nome, testo, segno]), [
        ['PICUS', 'Operativo', '#segno-ok'],
        ['Rendicontazione', 'Operativo', '#segno-ok'],
        [NOME_OSCURAMENTO, 'Operativo', '#segno-ok']
    ]);
});

test('CA-01 · un servizio rilevato 20 minuti prima del ciclo mostra le 08:40 nella propria riga', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, dati('OPERATIVO', TRE_OPERATIVI, { rilevatoIl: { oscuratore: '2026-12-05T07:40:00Z' } }), ADESSO);

    assert.ok(orari(rigaDi(p, NOME_OSCURAMENTO)).includes('08:40'), 'le 08:40 nella riga dell\'oscuramento');
    for (const nome of ['PICUS', 'Rendicontazione']) {
        // Le 09:00 nella propria riga sono corrette; le 08:40 no, perché appartengono all'oscuramento.
        assert.ok(orari(rigaDi(p, nome)).every(orario => orario === '09:00'), `solo le 09:00 nella riga di ${nome}`);
    }
});

test('CA-01 · controprova: ciclo alle 09:00 e oscuramento alle 08:59, ogni servizio ha il proprio orario attribuibile',
    { todo: 'difetto CA-1: orario per servizio non mostrato sotto i 2 minuti, UI #302' }, t => {
        conDocumento(t);
        const p = pagina();
        disegna(p, dati('OPERATIVO', TRE_OPERATIVI, { rilevatoIl: { oscuratore: '2026-12-05T07:59:00Z' } }), ADESSO);

        assert.ok(orari(rigaDi(p, NOME_OSCURAMENTO)).includes('08:59'),
            `la riga dell'oscuramento deve mostrare 08:59, orari nella riga: [${orari(rigaDi(p, NOME_OSCURAMENTO)).join(', ')}]`);
        for (const nome of ['PICUS', 'Rendicontazione']) {
            assert.ok(!orari(rigaDi(p, nome)).includes('08:59'), `le 08:59 non appartengono a ${nome}`);
        }
        verificaOrari(p, { PICUS: '09:00', Rendicontazione: '09:00', [NOME_OSCURAMENTO]: '08:59' });
    });

test('CA-01 · orari coincidenti: la pagina mostra le 09:00 e nessun orario diverso', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, dati('OPERATIVO', TRE_OPERATIVI), ADESSO);

    const mostrati = orariPagina(p);
    assert.ok(mostrati.includes('09:00'), 'le 09:00 sono visibili');
    assert.deepEqual([...new Set(mostrati)], ['09:00'], 'nessun orario diverso da quello di tutti i servizi');
});

test('CA-01 · controllo positivo: con orari coincidenti ogni servizio ha le 09:00 attribuibili',
    { todo: 'difetto CA-1: orario comune non associato ai servizi, UI #302' }, t => {
        conDocumento(t);
        const p = pagina();
        disegna(p, dati('OPERATIVO', TRE_OPERATIVI), ADESSO);

        verificaOrari(p, TUTTI_ALLE_09);
    });

test('CA-01 · due servizi alle 09:00 e oscuramento alle 08:40: ogni servizio ha il proprio orario attribuibile',
    { todo: 'difetto CA-1: orario comune non associato ai servizi, UI #302' }, t => {
        conDocumento(t);
        const p = pagina();
        disegna(p, dati('OPERATIVO', TRE_OPERATIVI, { rilevatoIl: { oscuratore: '2026-12-05T07:40:00Z' } }), ADESSO);

        verificaOrari(p, { PICUS: '09:00', Rendicontazione: '09:00', [NOME_OSCURAMENTO]: '08:40' });
    });

test('CA-01 · la riga dell\'id oscuratore mostra il nome pubblico «Oscuramento dati personali»', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, dati('OPERATIVO', TRE_OPERATIVI), ADESSO);

    assert.deepEqual(righe(p).map(r => r.nome), ['PICUS', 'Rendicontazione', 'Oscuramento dati personali']);
});

test('CA-01 · stati diversi hanno testi e simboli diversi, non solo colori diversi', t => {
    conDocumento(t);
    const stati = ['OPERATIVO', 'DEGRADATO', 'NON_DISPONIBILE'];
    const viste = stati.map(stato => {
        const p = pagina();
        disegna(p, dati('OPERATIVO', { picus: stato }), ADESSO);
        return righe(p)[0];
    });
    assert.deepEqual(viste.map(v => v.testo), ['Operativo', 'Rallentato', 'Non disponibile']);
    assert.equal(new Set(viste.map(v => v.testo)).size, stati.length);
    assert.equal(new Set(viste.map(v => v.segno)).size, stati.length);
});

// CA-2

/** Funzioni dei guasti isolati e come il riepilogo deve renderle riconoscibili (formulazione libera). */
const FUNZIONI = [
    { id: 'rendicontazione', nome: 'Rendicontazione', funzione: [/rendicontazione/i] },
    { id: 'oscuratore', nome: NOME_OSCURAMENTO, funzione: [/oscuramento/i, /dati personali/i] }
];
const altriNomi = id => Object.entries(NOMI).filter(([altro]) => altro !== id && altro !== 'picus').map(([, nome]) => nome);

for (const { id, nome } of FUNZIONI) {
    test(`CA-02 · guasto isolato di ${nome}: tipo parziale nel riepilogo, gli altri servizi mantengono il proprio stato`, t => {
        conDocumento(t);
        const p = pagina();
        disegna(p, dati('GUASTO_PARZIALE', { ...TRE_OPERATIVI, [id]: 'NON_DISPONIBILE' }), ADESSO);

        verificaGuastoParziale(p.riepilogo, p.riepilogoTesto);
        const vista = testi(p);
        assert.equal(vista[nome], 'Non disponibile');
        assert.deepEqual(Object.entries(vista).filter(([, testo]) => testo !== 'Operativo').map(([n]) => n), [nome]);
        assert.ok(orarioMostrato(p, RILEVAZIONE), 'la pagina mostra l\'ora dell\'ultima rilevazione');
    });
}

for (const { id, nome, funzione } of FUNZIONI) {
    test(`CA-02 · guasto isolato di ${nome}: il solo riepilogo rende riconoscibile la funzione coinvolta`,
        { todo: 'difetto CA-2: riepilogo senza funzione coinvolta, UI #302' }, t => {
            conDocumento(t);
            const p = pagina();
            disegna(p, dati('GUASTO_PARZIALE', { ...TRE_OPERATIVI, [id]: 'NON_DISPONIBILE' }), ADESSO);

            const riepilogo = p.riepilogoTesto.textContent;
            verificaGuastoParziale(p.riepilogo, p.riepilogoTesto);
            for (const parte of funzione) {
                assert.match(riepilogo, parte, `il riepilogo «${riepilogo}» deve rendere riconoscibile la funzione coinvolta`);
            }
            for (const altro of altriNomi(id)) {
                assert.ok(!riepilogo.includes(altro), `il riepilogo non indica come guasto ${altro}, che è operativo`);
            }
        });
}

// CA-3

test('CA-03 · indisponibilità di PICUS: interruzione generale, distinta dal guasto parziale', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, dati('INTERRUZIONE', { ...TRE_OPERATIVI, picus: 'NON_DISPONIBILE' }), ADESSO);

    assert.equal(p.riepilogo.dataset.stato, 'guasto');
    assert.ok(p.riepilogoTesto.textContent.trim().length > 0, 'il riepilogo ha un testo');
    assert.notEqual(p.riepilogoTesto.textContent, GUASTO_PARZIALE().testo, 'l\'interruzione generale non si legge come guasto parziale');
    assert.deepEqual(testi(p), { PICUS: 'Non disponibile', Rendicontazione: 'Operativo', [NOME_OSCURAMENTO]: 'Operativo' });
});

test('CA-03 · la degradazione si distingue dall\'indisponibilità nel testo, nel simbolo e nel riepilogo', t => {
    conDocumento(t);
    const degradata = pagina();
    const interrotta = pagina();
    disegna(degradata, dati('DEGRADATO', { ...TRE_OPERATIVI, picus: 'DEGRADATO' }), ADESSO);
    disegna(interrotta, dati('INTERRUZIONE', { ...TRE_OPERATIVI, picus: 'NON_DISPONIBILE' }), ADESSO);

    assert.equal(degradata.riepilogo.dataset.stato, 'attenzione');
    assert.notEqual(degradata.riepilogo.dataset.stato, interrotta.riepilogo.dataset.stato);
    assert.notEqual(degradata.riepilogoTesto.textContent, interrotta.riepilogoTesto.textContent);
    assert.notEqual(degradata.riepilogoSegno.getAttribute('href'), interrotta.riepilogoSegno.getAttribute('href'));
    const [picusDegradato] = righe(degradata);
    const [picusInterrotto] = righe(interrotta);
    assert.equal(picusDegradato.testo, 'Rallentato');
    assert.equal(picusInterrotto.testo, 'Non disponibile');
    assert.notEqual(picusDegradato.segno, picusInterrotto.segno);
});

// CA-4: «Stato non aggiornato» è il testo prescritto dal criterio, quindi si confronta esattamente.

const SCONOSCIUTI = { picus: 'SCONOSCIUTO', rendicontazione: 'SCONOSCIUTO', oscuratore: 'SCONOSCIUTO' };

test('CA-04 · rilevazione oltre la soglia (dichiarata dal servizio): «Stato non aggiornato» e orario dell\'ultima', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, dati('RILEVAZIONE_SCADUTA', SCONOSCIUTI), Date.parse('2026-12-05T08:06:00Z'));

    assert.equal(p.riepilogoTesto.textContent, 'Stato non aggiornato');
    assert.ok(orarioMostrato(p, RILEVAZIONE), 'resta visibile l\'ultimo orario realmente noto');
    assert.equal(p.avviso.hidden, false);
    assert.ok(p.avviso.textContent.length > 0);
    assert.ok(righe(p).every(r => r.testo === 'Stato non rilevato'));
});

test('CA-04 · file fermo oltre validoFinoA: la pagina lo tratta come scaduto anche se dice OPERATIVO', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, dati('OPERATIVO', { ...TRE_OPERATIVI, rendicontazione: 'NON_DISPONIBILE' }), Date.parse(VALIDO_FINO_A) + 1);

    assert.equal(p.riepilogoTesto.textContent, 'Stato non aggiornato');
    assert.ok(orarioMostrato(p, RILEVAZIONE), 'resta visibile l\'ultimo orario realmente noto');
    assert.equal(p.avviso.hidden, false);
    assert.ok(righe(p).every(r => r.testo === 'Stato non rilevato'), 'nessuno stato vecchio mostrato come attuale');
});

const MAI = () => dati('RILEVAZIONE_SCADUTA', SCONOSCIUTI, { ultimaRilevazione: null, validoFinoA: null });

test('CA-04 · rilevazione mai avvenuta: «Stato non aggiornato» senza un orario inventato', t => {
    conDocumento(t);
    const p = pagina();
    disegna(p, MAI(), ADESSO);

    assert.equal(p.riepilogoTesto.textContent, 'Stato non aggiornato');
    assert.deepEqual(orariPagina(p), [], 'nessun orario mostrato');
    assert.equal(p.avviso.hidden, false);
    assert.deepEqual(righe(p).map(r => [r.nome, r.testo]), [
        ['PICUS', 'Stato non rilevato'],
        ['Rendicontazione', 'Stato non rilevato'],
        [NOME_OSCURAMENTO, 'Stato non rilevato']
    ]);
});

test('CA-04 · rilevazione mai avvenuta: la pagina dice «Nessuna rilevazione disponibile»',
    { todo: 'CA-4: manca "Nessuna rilevazione disponibile", UI #302' }, t => {
        conDocumento(t);
        const p = pagina();
        disegna(p, MAI(), ADESSO);

        assert.equal(p.riepilogoTesto.textContent, 'Stato non aggiornato');
        const visibile = [p.riepilogoTesto, p.riepilogoOrario, ...(p.avviso.hidden ? [] : [p.avviso])]
            .map(nodo => nodo.textContent).join(' | ');
        assert.match(visibile, /Nessuna rilevazione disponibile/, `oggi la pagina mostra: «${visibile}»`);
    });

// Avvio della pagina sul markup reale

/** Documento finto costruito dal markup reale di index.html: risponde solo per gli elementi che il markup contiene. */
function documentoReale() {
    const html = readFileSync(new URL('../../main/resources/pagina-stato/index.html', import.meta.url), 'utf8');
    const corpo = html.match(/<body\b[^>]*>/)[0];
    const sorgente = corpo.match(/data-sorgente="([^"]*)"/)[1];
    const accesso = corpo.match(/data-accesso="([^"]*)"/)[1];
    const presenti = new Set([...html.matchAll(/\s(data-[a-z-]+)(?=[\s>=])/g)].map(m => m[1].slice(5)));
    const nodi = new Map();
    const documento = {
        hidden: false, body: { dataset: { sorgente, accesso } },
        createElement: tag => new NodoFinto(tag), createElementNS: (_, tag) => new NodoFinto(tag),
        // Un elemento mancante dal markup dà null, come nel browser.
        querySelector: selettore => {
            const nome = selettore.match(/^\[data-([a-z-]+)\]$/)?.[1];
            if (!nome || !presenti.has(nome)) return null;
            if (!nodi.has(nome)) nodi.set(nome, new NodoFinto('div'));
            return nodi.get(nome);
        },
        querySelectorAll: () => [],
        addEventListener() {}
    };
    return { html, sorgente, nodi, documento };
}

/** Sostituisce document, fetch e setInterval per la durata del test e registra le richieste. */
function conGlobali(t, documento, risposta) {
    const richieste = [];
    const originali = Object.fromEntries(['document', 'fetch', 'setInterval'].map(n => [n, Object.getOwnPropertyDescriptor(globalThis, n)]));
    const sostituti = {
        document: documento,
        fetch: async url => { richieste.push(String(url)); return Response.json(risposta); },
        setInterval: () => 0
    };
    for (const [nome, valore] of Object.entries(sostituti)) {
        Object.defineProperty(globalThis, nome, { configurable: true, writable: true, value: valore });
    }
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    return richieste;
}

/** Rilevazione recente: la pagina la considera valida qualunque sia l'ora in cui gira il test. */
function guastoRecente(id) {
    return dati('GUASTO_PARZIALE', { ...TRE_OPERATIVI, [id]: 'NON_DISPONIBILE' },
        { ultimaRilevazione: new Date(Date.now() - 30_000).toISOString(), validoFinoA: new Date(Date.now() + 270_000).toISOString() });
}

/** Dopo la lettura: tipo di guasto nel riepilogo, stato corretto di ogni servizio e ora dell'ultima rilevazione. */
function verificaVistaAvviata(nodi, risposta, guasto) {
    verificaGuastoParziale(nodi.get('riepilogo'), nodi.get('riepilogo-testo'));
    const vista = Object.fromEntries(nodi.get('servizi').children.map(riga =>
        [riga.querySelector('strong').textContent, riga.querySelector('.etichetta span').textContent]));
    const attesa = Object.fromEntries(Object.entries(NOMI).map(([id, nome]) => [nome, id === guasto ? 'Non disponibile' : 'Operativo']));
    assert.deepEqual(vista, attesa);
    const mostrati = [...nodi.values()].flatMap(orari);
    assert.ok(mostrati.includes(oraItaliana(risposta.ultimaRilevazione)), 'la pagina mostra l\'ora dell\'ultima rilevazione');
    assert.equal(nodi.get('avviso').hidden, true);
}

test('CA-01/CA-02 · sul markup reale di index.html la pagina legge data-sorgente e mostra stato e orario', async t => {
    const { html, nodi, documento } = documentoReale();
    assert.match(html, /<script src="stato\.js(?:\?[^"]*)?" type="module"><\/script>/);
    const risposta = guastoRecente('rendicontazione');
    const richieste = conGlobali(t, documento, risposta);

    await avviaPagina(documento);

    assert.deepEqual(richieste, ['stato.json']);
    verificaVistaAvviata(nodi, risposta, 'rendicontazione');
});

/** Attende che la condizione valga, rileggendola ogni 10 ms, entro un timeout breve. */
async function attendi(descrizione, condizione, timeoutMs = 2_000) {
    const limite = Date.now() + timeoutMs;
    while (!condizione()) {
        if (Date.now() > limite) assert.fail(`Entro ${timeoutMs} ms non si è verificato: ${descrizione}`);
        await new Promise(fatto => setTimeout(fatto, 10));
    }
}

test('CA-01/CA-04 · aprendo la pagina il modulo si avvia da solo: richiede stato.json e mostra i tre servizi', async t => {
    const { sorgente, nodi, documento } = documentoReale();
    const risposta = guastoRecente('oscuratore');
    const richieste = conGlobali(t, documento, risposta);

    // Una nuova istanza del modulo, caricata con il documento già pronto come fa il browser: il test non chiama avviaPagina.
    const modulo = new URL('../../main/resources/static/stato/stato.js', import.meta.url);
    modulo.searchParams.set('avvio', `${process.pid}-${Date.now()}`);
    await import(modulo.href);

    await attendi('prima richiesta a ' + sorgente, () => richieste.length > 0);
    assert.deepEqual(richieste, [sorgente]);
    await attendi('rendering dei tre servizi', () => (nodi.get('servizi')?.children ?? []).length === 3);
    verificaVistaAvviata(nodi, risposta, 'oscuratore');
});
