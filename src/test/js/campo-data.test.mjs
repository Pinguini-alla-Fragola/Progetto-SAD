/**
 * Campo data di PICUS: si scrive gg/mm/aaaa o si sceglie dal calendario; il campo originale, nascosto, riceve il valore
 * ISO con gli stessi eventi dell'utente. Per data e ora la scelta passa dagli orari e vale con Conferma.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import {
    collegaCampoData, impostaOrariCampo, isoDaTesto, maschera, orariProposti, scorriConRotella, settimaneDelMese, spostaMesi, testoDaIso
} from '../../main/resources/static/js/campo-data.js';
import { OrariAppuntamento } from '../../main/resources/static/js/orari-appuntamento.js';
import { ElementoFinto, creaCampoData, creaDocumento, registraEventi } from './supporto/documento-componenti.mjs';

const OGGI = { anno: 2026, mese: 12, giorno: 11 };

function prepara(opzioni = {}) {
    const documento = creaDocumento();
    const originale = creaCampoData(documento, opzioni);
    collegaCampoData(originale, { oggi: () => OGGI });
    const contenitore = originale.parentElement.querySelector('.data-campo');
    return {
        documento, originale, contenitore,
        testo: contenitore.querySelector('input'),
        apri: contenitore.querySelector('.data-apri'),
        pannello: documento.body.querySelector('.sel-pannello'),
        eventi: registraEventi(originale)
    };
}

const giorno = (pannello, iso) => pannello.querySelector(`.cal-giorno[data-giorno="${iso}"]`);
const pulsante = (pannello, testo) => pannello.querySelectorAll('.cal-piede button').find(nodo => nodo.textContent === testo);

test('il testo scritto si legge in più forme; un anno di due cifre va nel secolo giusto', () => {
    assert.equal(isoDaTesto('14/05/1987', false), '1987-05-14');
    assert.equal(isoDaTesto('1.5.87', false, 2026), '1987-05-01');
    assert.equal(isoDaTesto('1-5-30', false, 2026), '2030-05-01');
    assert.equal(isoDaTesto('1/5/37', false, 2026), '1937-05-01');
    assert.equal(isoDaTesto('', false), '', 'vuoto resta vuoto');
    assert.equal(isoDaTesto('31/02/2026', false), null, 'il 31 febbraio non esiste');
    assert.equal(isoDaTesto('ieri', false), null);
    assert.equal(isoDaTesto('14/05/198', false), null, 'l’anno ha due o quattro cifre');
    assert.equal(isoDaTesto('140/5/1987', false), null);
    assert.equal(isoDaTesto('14/05/1987 x', false), null, 'niente lettere oltre «alle» e «ore»');
    assert.equal(isoDaTesto(`${'1 '.repeat(5000)}x`, true), null, 'un testo lungo non valido si scarta subito');
    assert.equal(isoDaTesto('15/12/2026 10:30', true), '2026-12-15T10:30');
    assert.equal(isoDaTesto('15/12/2026 alle 9.05', true), '2026-12-15T09:05');
    assert.equal(isoDaTesto('15/12/2026', true), null, 'data e ora vuole anche l’ora');
    assert.equal(isoDaTesto('15/12/2026 24:00', true), null);
    assert.equal(isoDaTesto('15/12/2026 ore 9:5', true), null, 'i minuti hanno due cifre');
    assert.equal(isoDaTesto('15/12/2026, 9:05', true), '2026-12-15T09:05');
    assert.equal(isoDaTesto('15/12/2026 ore 10.30', true), '2026-12-15T10:30');
    assert.equal(isoDaTesto('15/12/2026 9/30', true), null, 'fra ore e minuti solo due punti o punto');
    assert.equal(isoDaTesto('15 alle 12 ore 2026', false), null, '«alle» e «ore» solo fra data e ora');
    assert.equal(isoDaTesto('15/12/2026alle 10:30', true), null);
    assert.equal(isoDaTesto('15/12.2026', false), null, 'lo stesso separatore fra giorno, mese e anno');
    assert.equal(isoDaTesto('14 5 1987', false), '1987-05-14');
    assert.equal(isoDaTesto('15/12/2026 10:30', false), null, 'la data sola non prende l’ora');
});

test('dal valore ISO al testo del campo, e la maschera aggiunge barre, spazio e due punti', () => {
    assert.equal(testoDaIso('1987-05-14', false), '14/05/1987');
    assert.equal(testoDaIso('2026-12-15T10:30', true), '15/12/2026 10:30');
    assert.equal(testoDaIso('', false), '');
    assert.equal(maschera('1405', false), '14/05');
    assert.equal(maschera('14051987123', false), '14/05/1987', 'oltre la data le cifre in più si perdono');
    assert.equal(maschera('151220261030', true), '15/12/2026 10:30');
    assert.equal(maschera('1', true), '1');
});

test('il mese si mostra in sei settimane da lunedì; i mesi si spostano senza uscire dal mese', () => {
    const settimane = settimaneDelMese(2026, 12);
    assert.equal(settimane.length, 6);
    assert.deepEqual(settimane[0][0], { anno: 2026, mese: 11, giorno: 30 }, 'dicembre 2026 inizia di martedì');
    assert.deepEqual(settimane[0][1], { anno: 2026, mese: 12, giorno: 1 });
    assert.deepEqual(spostaMesi({ anno: 2026, mese: 1, giorno: 31 }, 1), { anno: 2026, mese: 2, giorno: 28 });
    assert.deepEqual(spostaMesi({ anno: 2026, mese: 1, giorno: 15 }, -1), { anno: 2025, mese: 12, giorno: 15 });
});

test('gli orari vanno dalle 7 alle 21:30 ogni mezz’ora, con quello scelto anche se fuori dalla mezz’ora', () => {
    const orari = orariProposti();
    assert.equal(orari[0], '07:00');
    assert.equal(orari.at(-1), '21:30');
    assert.equal(orari.length, 30);
    assert.ok(orariProposti('10:15').includes('10:15'));
    assert.equal(orariProposti('10:15').indexOf('10:15'), orariProposti('10:15').indexOf('10:00') + 1);
    const conPrima = orariProposti('06:45');
    assert.deepEqual(conPrima.slice(0, 2), ['06:45', '07:00'], 'l’orario fuori dalla mezz’ora resta in ordine cronologico');
    assert.deepEqual(conPrima, [...conPrima].sort((a, b) => a.localeCompare(b)));
});

test('il campo originale resta nel modulo, nascosto; il testo mostra il suo valore', () => {
    const { originale, testo, apri } = prepara({ valore: '1987-05-14' });
    assert.ok(originale.classList.contains('sel-originale'));
    assert.equal(originale.tabIndex, -1);
    assert.equal(testo.value, '14/05/1987');
    assert.equal(testo.placeholder, 'gg/mm/aaaa');
    assert.equal(testo.getAttribute('aria-label'), 'Data di nascita');
    assert.ok(testo.classList.contains('form-control'));
    assert.equal(apri.getAttribute('aria-haspopup'), 'dialog');
    assert.equal(apri.getAttribute('aria-label'), 'Scegli dal calendario: Data di nascita');
});

test('scritta a mano, la data passa al campo originale in ISO con input e change, e il testo si ordina', async () => {
    const { originale, testo, eventi } = prepara();
    testo.value = '1/5/87';
    testo.dispatchEvent(new Event('change'));
    assert.equal(originale.value, '1987-05-01');
    assert.deepEqual(eventi, ['input', 'change']);
    assert.equal(testo.value, '01/05/1987');
    assert.equal(originale.validationMessage, '');
});

test('una data che non esiste svuota il campo originale e lo segna come non valido', () => {
    const { originale, testo } = prepara({ valore: '1987-05-14' });
    testo.value = '31/02/1987';
    testo.dispatchEvent(new Event('change'));
    assert.equal(originale.value, '');
    assert.equal(originale.validationMessage, 'Scrivi la data come gg/mm/aaaa.');
    assert.equal(testo.getAttribute('aria-invalid'), 'true');
    assert.equal(testo.value, '31/02/1987', 'il testo resta, così si corregge');
});

test('un valore scritto dal codice nel campo originale si vede subito nel testo', () => {
    const { originale, testo } = prepara();
    originale.value = '2026-03-14';
    assert.equal(testo.value, '14/03/2026');
});

test('il calendario si apre sul mese della data, la segna e un giorno scelto si scrive e chiude', () => {
    const { originale, apri, pannello, eventi, documento } = prepara({ valore: '1987-05-14' });
    apri.clic();
    assert.equal(apri.getAttribute('aria-expanded'), 'true');
    assert.equal(pannello.hidden, false);
    assert.equal(pannello.getAttribute('role'), 'dialog');
    assert.equal(pannello.querySelector('.cal-mese').textContent, 'maggio 1987');
    const scelto = giorno(pannello, '1987-05-14');
    assert.equal(scelto.getAttribute('aria-pressed'), 'true');
    assert.equal(scelto.getAttribute('aria-label'), 'giovedì 14 maggio 1987');
    assert.equal(documento.activeElement, scelto, 'il fuoco va sul giorno scelto');

    giorno(pannello, '1987-05-20').clic();
    assert.equal(originale.value, '1987-05-20');
    assert.deepEqual(eventi, ['input', 'change']);
    assert.equal(pannello.hidden, true);
    assert.equal(documento.activeElement, apri);
});

test('senza data il calendario si apre su oggi; Oggi sceglie oggi, Cancella svuota', () => {
    const { originale, apri, pannello } = prepara();
    apri.clic();
    assert.equal(pannello.querySelector('.cal-mese').textContent, 'dicembre 2026');
    assert.equal(giorno(pannello, '2026-12-11').getAttribute('aria-current'), 'date');
    assert.equal(pulsante(pannello, 'Cancella').disabled, true, 'niente da cancellare');
    pulsante(pannello, 'Oggi').clic();
    assert.equal(originale.value, '2026-12-11');

    apri.clic();
    pulsante(pannello, 'Cancella').clic();
    assert.equal(originale.value, '');
});

test('i giorni fuori da min e max sono spenti, come le frecce verso mesi fuori limite', () => {
    const { apri, pannello } = prepara({ min: '2026-12-11', max: '2027-01-31' });
    apri.clic();
    assert.equal(giorno(pannello, '2026-12-10').disabled, true);
    assert.equal(giorno(pannello, '2026-12-11').disabled, false);
    const [prima, , dopo] = pannello.querySelector('.cal-testa').children;
    assert.equal(prima.disabled, true, 'novembre è tutto prima di min');
    assert.equal(dopo.disabled, false);
    dopo.clic();
    assert.equal(pannello.querySelector('.cal-mese').textContent, 'gennaio 2027');
    assert.equal(pannello.querySelector('.cal-testa').children[2].disabled, true, 'febbraio è dopo max');
});

test('tastiera nel calendario: frecce per i giorni, Pagina giù per il mese dopo, Esc chiude senza scrivere', () => {
    const { originale, apri, pannello, documento } = prepara({ valore: '2026-01-31' });
    apri.clic();
    documento.activeElement.tasto('ArrowRight');
    assert.equal(documento.activeElement.dataset.giorno, '2026-02-01', 'il mese cambia da solo');
    assert.equal(pannello.querySelector('.cal-mese').textContent, 'febbraio 2026');
    documento.activeElement.tasto('ArrowDown');
    assert.equal(documento.activeElement.dataset.giorno, '2026-02-08');
    documento.activeElement.tasto('PageDown');
    assert.equal(documento.activeElement.dataset.giorno, '2026-03-08');
    documento.activeElement.tasto('Home');
    assert.equal(documento.activeElement.dataset.giorno, '2026-03-02', 'Inizio va al lunedì');
    documento.activeElement.tasto('Escape');
    assert.equal(pannello.hidden, true);
    assert.equal(originale.value, '2026-01-31');
});

test('dall’elenco degli anni si torna ai giorni dello stesso mese nell’anno scelto', () => {
    const { apri, pannello, documento } = prepara({ valore: '1987-05-14', min: '1900-01-01' });
    apri.clic();
    pannello.querySelector('.cal-mese').clic();
    const anni = pannello.querySelectorAll('.cal-anno-voce');
    assert.equal(anni[0].textContent, '2046', 'senza max l’elenco arriva a vent’anni da oggi');
    assert.equal(anni.at(-1).textContent, '1906', 'e risale a centoventi anni fa, entro min');
    assert.equal(documento.activeElement.textContent, '1987');
    pannello.querySelector('.cal-anno-voce[data-anno="1990"]').clic();
    assert.equal(pannello.querySelector('.cal-mese').textContent, 'maggio 1990');
});

test('data e ora: si sceglie il giorno, poi l’orario, e vale solo con Conferma', () => {
    const { originale, testo, apri, pannello, eventi } = prepara({ type: 'datetime-local', min: '2026-12-11T12:00', etichetta: 'Data e ora' });
    assert.equal(testo.placeholder, 'gg/mm/aaaa hh:mm');
    apri.clic();
    assert.equal(pulsante(pannello, 'Conferma').disabled, true);
    giorno(pannello, '2026-12-11').clic();
    const ora = valore => pannello.querySelector(`.cal-ora[data-ora="${valore}"]`);
    assert.equal(ora('11:30').disabled, true, 'prima di min, nel giorno di min');
    assert.equal(ora('12:00').disabled, false);
    assert.deepEqual(eventi, [], 'il giorno da solo non scrive');

    giorno(pannello, '2026-12-15').clic();
    assert.equal(ora('09:00').disabled, false, 'gli altri giorni hanno tutti gli orari');
    ora('10:30').clic();
    assert.equal(ora('10:30').getAttribute('aria-pressed'), 'true');
    pulsante(pannello, 'Conferma').clic();
    assert.equal(originale.value, '2026-12-15T10:30');
    assert.equal(testo.value, '15/12/2026 10:30');
    assert.deepEqual(eventi, ['input', 'change']);
    assert.equal(pannello.hidden, true);
});

test('la rotella del mouse scorre di lato la riga degli orari, senza superarne i bordi', () => {
    const riga = { scrollWidth: 1200, clientWidth: 300, scrollLeft: 0 };
    const rotella = (deltaY, altro = {}) => {
        const evento = { deltaY, deltaX: 0, deltaMode: 0, ctrlKey: false, defaultPrevented: false, ...altro,
            preventDefault() { this.defaultPrevented = true; } };
        scorriConRotella(riga, evento);
        return evento;
    };
    assert.ok(rotella(120).defaultPrevented, 'la pagina sotto non scorre');
    assert.equal(riga.scrollLeft, 120);
    rotella(3, { deltaMode: 1 });
    assert.equal(riga.scrollLeft, 240, 'Firefox conta in righe');
    rotella(5000);
    assert.equal(riga.scrollLeft, 900, 'si ferma all’ultimo orario');
    rotella(-5000);
    assert.equal(riga.scrollLeft, 0);
    assert.equal(rotella(120, { ctrlKey: true }).defaultPrevented, false, 'Ctrl con la rotella resta lo zoom');
    assert.equal(rotella(10, { deltaX: 40 }).defaultPrevented, false, 'il trackpad scorre già di lato');
    const corta = { scrollWidth: 300, clientWidth: 300, scrollLeft: 0 };
    const evento = { deltaY: 120, deltaX: 0, deltaMode: 0, preventDefault() { assert.fail('una riga che non scorre lascia la rotella alla pagina'); } };
    scorriConRotella(corta, evento);

    const { apri, pannello } = prepara({ type: 'datetime-local', etichetta: 'Data e ora' });
    apri.clic();
    const orari = pannello.querySelector('.cal-ore-scelte');
    Object.assign(orari, { scrollWidth: 1200, clientWidth: 300, scrollLeft: 0 });
    orari.dispatchEvent({ type: 'wheel', deltaY: 100, deltaX: 0, deltaMode: 0, preventDefault() {} });
    assert.equal(orari.scrollLeft, 100, 'la riga del calendario ascolta la rotella');
});

test('data e ora: Annulla chiude senza cambiare; l’orario non sulla mezz’ora resta fra quelli proposti', () => {
    const { originale, apri, pannello } = prepara({ type: 'datetime-local', valore: '2026-12-15T10:15' });
    apri.clic();
    assert.equal(pannello.querySelector('.cal-ora[data-ora="10:15"]').getAttribute('aria-pressed'), 'true');
    giorno(pannello, '2026-12-16').clic();
    pulsante(pannello, 'Annulla').clic();
    assert.equal(originale.value, '2026-12-15T10:15');
    assert.equal(pannello.hidden, true);
});

test('spento o in sola lettura, il calendario non si apre; data-nativo lascia il campo del sistema', () => {
    const { originale, testo, apri, pannello } = prepara();
    originale.disabled = true;
    // Senza MutationObserver nel documento finto lo stato si copia al prossimo cambio di valore.
    originale.value = '2026-01-02';
    assert.equal(testo.disabled, true);
    assert.equal(apri.disabled, true);
    apri.clic();
    assert.equal(pannello.hidden, true);

    const documento = creaDocumento();
    const nativo = creaCampoData(documento);
    nativo.setAttribute('data-nativo', '');
    assert.equal(collegaCampoData(nativo), null);
});

/** Un clic che risale ai genitori e ricorda se qualcuno ha annullato l'azione predefinita. */
function clicCheRisale(nodo) {
    const evento = { type: 'click', target: nodo, defaultPrevented: false, preventDefault() { this.defaultPrevented = true; }, stopPropagation() {} };
    for (let corrente = nodo; corrente; corrente = corrente.parentElement) corrente.dispatchEvent(evento);
    return evento;
}

test('il clic sul testo dell’etichetta porta al campo di PICUS, non al calendario nativo del campo nascosto', () => {
    const documento = creaDocumento();
    const originale = creaCampoData(documento);
    const etichetta = originale.parentElement;
    const scritta = new ElementoFinto('span', documento);
    scritta.textContent = 'Data di nascita';
    etichetta.prepend(scritta);
    etichetta.cloneNode = () => ({ querySelectorAll: () => [], textContent: 'Data di nascita' });
    Object.defineProperty(originale, 'labels', { value: [etichetta] });
    collegaCampoData(originale, { oggi: () => OGGI });
    const contenitore = etichetta.querySelector('.data-campo');
    const testo = contenitore.querySelector('input');

    const evento = clicCheRisale(scritta);
    assert.equal(evento.defaultPrevented, true, 'l’etichetta non attiva il campo nascosto');
    assert.equal(documento.activeElement, testo);

    const sulPulsante = clicCheRisale(contenitore.querySelector('.data-apri'));
    assert.equal(sulPulsante.defaultPrevented, false, 'il pulsante del calendario fa il suo lavoro');
});

const FASCE = [
    { giorno: 1, inizio: '09:00', fine: '11:00' },
    { giorno: 1, inizio: '14:00', fine: '16:00' },
    { giorno: 3, inizio: '09:15', fine: '11:30' },
    { giorno: 3, inizio: '21:45', fine: '23:15' }
];
const AVVISO = 'Orario fuori dalle fasce dell’OPT. Verifica l’accordo con l’erogatore';

function appuntamento(opzioni = {}, adesso = '2026-12-28T07:00:00Z') {
    const campo = prepara({ type: 'datetime-local', min: '2026-12-28T08:00', ...opzioni });
    impostaOrariCampo(campo.originale, new OrariAppuntamento(FASCE, () => new Date(adesso)));
    campo.apri.clic();
    const ora = valore => campo.pannello.querySelector('.cal-ora[data-ora="' + valore + '"]');
    return { ...campo, ora, avviso: () => campo.pannello.querySelector('.cal-avviso')?.textContent };
}

test('#659 · i suggerimenti ordinano aperture, mezze ore e minuti fuori griglia senza doppioni', () => {
    const orari = new OrariAppuntamento(FASCE);
    const griglia = ['09:00', '10:00', '13:37', '21:45'];
    assert.deepEqual(orari.suggerimenti('2026-12-30', griglia, '09:17'), [
        '09:00', '09:15', '09:17', '09:30', '10:00', '10:30', '11:00',
        '13:37', '21:45', '22:00', '22:30', '23:00'
    ]);
});

test('#723 · l’ora a fuoco si sposta fra gli altri orari senza cambiare la bozza', () => {
    const { documento, originale, apri, pannello } = prepara({
        type: 'datetime-local', valore: '2026-12-28T14:00'
    });
    apri.clic();
    pannello.querySelector('.cal-ora[data-ora="14:00"]').focus();
    documento.activeElement.tasto('ArrowLeft');
    impostaOrariCampo(originale, new OrariAppuntamento(FASCE, () => new Date('2026-12-28T07:00Z')));

    const [ora] = pannello.querySelectorAll('.cal-ora[tabindex="0"]');
    assert.ok(documento.activeElement === ora);
    assert.equal(ora.dataset.ora, '13:30');
    assert.equal(ora.parentElement.hidden, false);
    assert.equal(pannello.querySelector('.cal-altri-orari').getAttribute('aria-expanded'), 'true');
    assert.equal(ora.getAttribute('aria-pressed'), 'false');
    assert.equal(originale.value, '2026-12-28T14:00');
});

test('#731 · le 14:30 e il contorno restano sopra i comandi quando arrivano le fasce', () => {
    const { documento, originale, apri, pannello, eventi } = prepara({
        type: 'datetime-local', valore: '2026-12-28T14:00'
    });
    apri.clic();
    pannello.querySelector('.cal-ora[data-ora="14:00"]').focus();
    documento.activeElement.tasto('ArrowRight');
    impostaOrariCampo(originale, new OrariAppuntamento(FASCE, () => new Date('2026-12-27T09:00Z')));

    const ora = documento.activeElement;
    assert.equal(ora.dataset.ora, '14:30');
    assert.deepEqual(pannello.querySelectorAll('.cal-ora[tabindex="0"]').map(n => n.dataset.ora), ['14:30']);
    // Il DOM finto non impagina né propaga focusin. Riproduci la posizione dopo il ridisegno a 320 × 700.
    const cal = pannello.querySelector('.cal');
    cal.scrollTop = 18;
    cal.getBoundingClientRect = () => ({ top: 136, bottom: 700 });
    const piede = pannello.querySelector('.cal-piede');
    piede.getBoundingClientRect = () => ({ top: 631, bottom: 700 });
    ora.getBoundingClientRect = () => ({ top: 682 - cal.scrollTop, bottom: 718 - cal.scrollTop });
    cal.dispatchEvent({ type: 'focusin', target: ora });
    assert.ok(ora.getBoundingClientRect().bottom + 4 <= piede.getBoundingClientRect().top);
    assert.ok(ora.getBoundingClientRect().top - 4 >= cal.getBoundingClientRect().top);
    const scorrimento = cal.scrollTop;
    cal.dispatchEvent({ type: 'focusin', target: ora });
    assert.equal(cal.scrollTop, scorrimento, 'nessuno spostamento se l’ora è già visibile');
    assert.equal(originale.value, '2026-12-28T14:00');
    assert.deepEqual(eventi, []);
});

test('#731 · Tab mantiene visibili anche gli altri orari e i comandi fissi non spostano la griglia', () => {
    const { pannello, ora } = appuntamento({ valore: '2026-12-28T14:00' });
    const cal = pannello.querySelector('.cal');
    const altri = pannello.querySelector('.cal-altri-orari');
    cal.scrollTop = 0;
    cal.getBoundingClientRect = () => ({ top: 100, bottom: 740 });
    pannello.querySelector('.cal-piede').getBoundingClientRect = () => ({ top: 671, bottom: 740 });
    altri.getBoundingClientRect = () => ({ top: 634 - cal.scrollTop, bottom: 670 - cal.scrollTop });
    cal.dispatchEvent({ type: 'focusin', target: altri });
    assert.ok(altri.getBoundingClientRect().bottom + 4 <= 671, 'il pulsante era visibile solo senza il contorno');
    const scorrimento = cal.scrollTop;
    cal.dispatchEvent({ type: 'focusin', target: pulsante(pannello, 'Annulla') });
    assert.equal(cal.scrollTop, scorrimento);
    const prima = ora('09:00');
    prima.getBoundingClientRect = () => ({ top: 106 - cal.scrollTop, bottom: 142 - cal.scrollTop });
    cal.dispatchEvent({ type: 'focusin', target: prima });
    assert.ok(prima.getBoundingClientRect().top - 4 >= 100, 'anche il bordo superiore resta visibile');
});

test('#731 · un clic o un tocco vicino alla barra non sposta l’ora prima del rilascio', () => {
    const { pannello, ora, originale } = appuntamento({ valore: '2026-12-28T14:00' });
    const cal = pannello.querySelector('.cal');
    cal.scrollTop = 69;
    pannello.querySelector('.cal-piede').getBoundingClientRect = () => ({ top: 631, bottom: 700 });
    const destinazione = ora('14:30');
    destinazione.getBoundingClientRect = () => ({ top: 682 - cal.scrollTop, bottom: 718 - cal.scrollTop });
    const corrisponde = destinazione.matches.bind(destinazione);
    destinazione.matches = selettore => selettore !== ':focus-visible' && corrisponde(selettore);

    destinazione.focus();
    cal.dispatchEvent({ type: 'focusin', target: destinazione });
    assert.equal(cal.scrollTop, 69, 'il pulsante rimane sotto il puntatore fra pressione e rilascio');
    destinazione.clic();
    assert.equal(ora('14:30').getAttribute('aria-pressed'), 'true');
    assert.equal(originale.value, '2026-12-28T14:00');
    pulsante(pannello, 'Conferma').clic();
    assert.equal(originale.value, '2026-12-28T14:30');
});

test('#659 · le fasce arrivate dopo la freccia conservano l’ora a fuoco senza confermare la bozza', () => {
    const { documento, originale, apri, pannello, eventi } = prepara({
        type: 'datetime-local', valore: '2026-12-28T13:30'
    });
    const ora = valore => pannello.querySelector(`.cal-ora[data-ora="${valore}"]`);
    apri.clic();
    ora('13:30').focus();
    documento.activeElement.tasto('ArrowRight');
    assert.ok(documento.activeElement === ora('14:00'), 'focus sulle 14:00 dopo la freccia');

    impostaOrariCampo(originale, new OrariAppuntamento(FASCE, () => new Date('2026-12-28T07:00Z')));
    assert.equal(documento.activeElement?.dataset.ora, '14:00');
    assert.ok(documento.activeElement === ora('14:00'), 'focus sulle 14:00 dopo la rilettura');
    assert.deepEqual(pannello.querySelectorAll('.cal-ora[tabindex="0"]').map(n => n.dataset.ora), ['14:00']);
    assert.equal(ora('13:30').getAttribute('aria-pressed'), 'true');
    assert.equal(ora('14:00').getAttribute('aria-pressed'), 'false');

    // Il DOM finto richiede il clic che il browser genera premendo Invio sul pulsante attivo.
    documento.activeElement.clic();
    assert.equal(ora('14:00').getAttribute('aria-pressed'), 'true');
    assert.equal(originale.value, '2026-12-28T13:30');
    assert.deepEqual(eventi, []);
    pulsante(pannello, 'Conferma').clic();
    assert.equal(originale.value, '2026-12-28T14:00');
    assert.deepEqual(eventi, ['input', 'change']);
});

test('#659 · la rilettura conserva i comandi e non rimette il focus su un’ora disabilitata', () => {
    const { documento, originale, pannello, ora } = appuntamento({ valore: '2026-12-28T13:30' });
    pulsante(pannello, 'Annulla').focus();
    impostaOrariCampo(originale, null);
    assert.ok(documento.activeElement === pulsante(pannello, 'Annulla'), 'focus su Annulla');
    assert.equal(pulsante(pannello, 'Conferma').tabIndex, 0);

    ora('14:00').focus();
    originale.max = '2026-12-28T13:30';
    impostaOrariCampo(originale, new OrariAppuntamento(FASCE, () => new Date('2026-12-28T07:00Z')));
    assert.equal(ora('14:00').disabled, true);
    assert.equal(ora('14:00').tabIndex, -1);
    assert.ok(documento.activeElement === giorno(pannello, '2026-12-28'), 'focus sul giorno se l’ora è disabilitata');
    assert.equal(ora('13:30').tabIndex, 0);
});

test('#659 · pausa, fine esclusa, inizio preciso, cambio giorno e conferma separata', () => {
    const { pannello, ora, originale, avviso, eventi } = appuntamento();
    assert.equal(giorno(pannello, '2026-12-27').disabled, true);
    const lunedi = giorno(pannello, '2026-12-28');
    assert.match(lunedi.getAttribute('aria-label'), /orari dell’OPT/);
    assert.ok(lunedi.classList.contains('in-fascia'));
    lunedi.clic();
    assert.match(pannello.textContent, /09:00–11:00, 14:00–16:00/);
    assert.equal(ora('09:00').tabIndex, 0);
    assert.equal(ora('09:00').getAttribute('aria-pressed'), 'false');
    for (const fuori of ['11:00', '13:30', '16:00']) {
        assert.equal(ora(fuori).classList.contains('in-fascia'), false);
        ora(fuori).clic();
        assert.equal(avviso(), AVVISO);
    }
    ora('14:00').clic();
    assert.match(ora('14:00').getAttribute('aria-label'), /in fascia/);
    assert.equal(avviso(), undefined);
    giorno(pannello, '2026-12-29').clic();
    assert.match(pannello.textContent, /Nessuna fascia/);
    assert.equal(ora('14:00').getAttribute('aria-pressed'), 'true');
    assert.equal(avviso(), AVVISO);
    giorno(pannello, '2026-12-30').clic();
    assert.ok(ora('21:45').classList.contains('in-fascia'));
    assert.ok(ora('23:00').classList.contains('in-fascia'));
    ora('09:15').clic();
    assert.equal(avviso(), undefined);
    assert.deepEqual(eventi, []);
    pulsante(pannello, 'Conferma').clic();
    assert.equal(originale.value, '2026-12-30T09:15');
    assert.deepEqual(eventi, ['input', 'change']);
});

test('#659 · digitazione, avviso identico, tastiera, annullamento e nuovo mese', () => {
    const { originale, testo, ora, pannello, apri, documento } = appuntamento({ valore: '2026-12-28T13:37' });
    const nota = originale.parentElement.querySelector('.data-orari');
    assert.equal(nota.textContent, AVVISO);
    assert.ok(testo.getAttribute('aria-describedby').includes(nota.id));
    assert.equal(ora('13:37').getAttribute('aria-pressed'), 'true');
    ora('13:37').tasto('ArrowRight');
    assert.ok(documento.activeElement === ora('14:00'), 'focus sulla prima ora successiva alle 13:37');
    ora('14:00').clic();
    giorno(pannello, '2026-12-28').tasto('PageDown');
    assert.ok(giorno(pannello, '2027-01-04').classList.contains('in-fascia'));
    pulsante(pannello, 'Annulla').clic();
    assert.equal(originale.value, '2026-12-28T13:37');
    for (const orario of ['16:00', '13:30', '14:00']) {
        testo.value = '28/12/2026 ' + orario;
        testo.dispatchEvent({ type: 'input' });
        assert.equal(nota.textContent, orario === '14:00' ? '' : AVVISO);
        testo.dispatchEvent({ type: 'change' });
    }
    apri.clic();
    assert.equal(ora('14:00').getAttribute('aria-pressed'), 'true');
});

for (const [orario, atteso] of [['13:59', AVVISO], ['14:00', ''], ['15:59', ''], ['16:00', AVVISO]]) {
    test('#659 · alle ' + orario + ' calendario e digitazione comunicano lo stesso esito al minuto', () => {
        const iso = '2026-12-28T' + orario;
        const daCalendario = appuntamento({ valore: '2026-12-29T' + orario });
        giorno(daCalendario.pannello, '2026-12-28').clic();
        const avviso = daCalendario.pannello.querySelector('.cal-avviso');
        assert.equal(avviso?.textContent ?? '', atteso, 'avviso nel calendario');
        assert.equal(avviso?.getAttribute('role') ?? '', atteso && 'status', 'annuncio nel calendario');
        pulsante(daCalendario.pannello, 'Conferma').clic();
        assert.equal(daCalendario.originale.value, iso, 'scelta consentita anche fuori fascia');

        const { pannello, originale, testo } = appuntamento();
        pulsante(pannello, 'Annulla').clic();
        testo.value = '28/12/2026 ' + orario;
        testo.dispatchEvent({ type: 'input' });
        testo.dispatchEvent({ type: 'change' });
        const nota = originale.parentElement.querySelector('.data-orari');
        assert.equal(originale.value, iso, 'ora digitata conservata');
        assert.equal(nota.textContent, atteso, 'avviso sul campo');
        assert.equal(nota.getAttribute('role'), 'status', 'annuncio sul campo');
        assert.equal(nota.hidden, !atteso, 'avviso visibile solo fuori fascia');
    });
}

test('#659 · limite al minuto, cambio d’ora di Roma e nessuna apertura residua', () => {
    const parziale = appuntamento({ min: '2026-12-28T10:42', max: '2026-12-28T10:49' });
    giorno(parziale.pannello, '2026-12-28').clic();
    assert.equal(parziale.ora('10:42').tabIndex, 0);
    assert.equal(parziale.ora('10:30').disabled, true);
    assert.equal(parziale.ora('14:00').disabled, true);
    const tardi = appuntamento({}, '2026-12-28T14:59:01Z');
    assert.equal(giorno(tardi.pannello, '2026-12-28').classList.contains('in-fascia'), false);
    const domenica = new OrariAppuntamento([{ giorno: 7, inizio: '02:15', fine: '02:45' }],
        () => new Date('2026-01-01T00:00Z'));
    assert.equal(domenica.primaUtile('2026-03-29'), null, 'ora saltata');
    assert.equal(domenica.primaUtile('2026-10-25'), '02:15', 'prima occorrenza');
});

test('#659 · orari da completare, errore e ripristino del campo ordinario', () => {
    const { originale, pannello } = appuntamento({ valore: '2026-12-28T14:00' });
    for (const [fasce, messaggio] of [[[], 'Orari da completare'], [null, 'Orari non disponibili']]) {
        impostaOrariCampo(originale, new OrariAppuntamento(fasce, () => new Date('2026-12-28T07:00Z')));
        assert.ok(pannello.textContent.includes(messaggio));
        assert.ok(pannello.querySelector('.in-fascia') === null, 'nessuna fascia evidenziata');
        assert.equal(pulsante(pannello, 'Conferma').disabled, false);
    }
    impostaOrariCampo(originale, null);
    assert.ok(pannello.querySelector('.cal-legenda') === null, 'legenda rimossa dal calendario ordinario');
    assert.equal(originale.parentElement.querySelector('.data-orari').hidden, true);
    assert.equal(originale.value, '2026-12-28T14:00');
});

test('#659 · con le fasce il giorno scelto sta accanto al mese: prima le ore in fascia, gli altri orari chiusi', () => {
    const { pannello, ora } = appuntamento();
    assert.ok(pannello.querySelector('.cal-con-fasce'), 'mese e giorno su due colonne');
    giorno(pannello, '2026-12-28').clic();
    assert.match(pannello.querySelector('.cal-giorno-riceve').textContent, /L’OPT riceve/);
    const [inFascia, altri] = pannello.querySelectorAll('.cal-ore-griglia');
    assert.ok(inFascia.children.every(voce => voce.classList.contains('in-fascia')));
    assert.ok(altri.children.every(voce => !voce.classList.contains('in-fascia')));
    const apri = pannello.querySelector('.cal-altri-orari');
    assert.equal(apri.getAttribute('aria-expanded'), 'false');
    assert.equal(altri.hidden, true, 'gli orari fuori fascia restano chiusi finché servono');
    apri.clic();
    const aperti = pannello.querySelectorAll('.cal-ore-griglia')[1];
    assert.equal(aperti.hidden, false);
    ora('13:30').clic();
    assert.equal(pannello.querySelector('.cal-altri-orari').getAttribute('aria-expanded'), 'true',
        'con un’ora fuori fascia scelta restano aperti');

    giorno(pannello, '2026-12-29').clic();
    assert.match(pannello.textContent, /Nessuna fascia per questo giorno/);
    assert.equal(pannello.querySelector('.cal-altri-orari'), null, 'senza fasce c’è una sola griglia');
});

test('#656 · chiudendo «Altri orari» il Tab passa a un’ora visibile senza cambiare la scelta', () => {
    const { documento, pannello, ora } = appuntamento({ valore: '2026-12-28T13:30' });
    const raggiungibili = () => pannello.querySelectorAll('.cal-ora[tabindex="0"]').map(voce => voce.dataset.ora);
    const altri = () => pannello.querySelector('.cal-altri-orari');
    assert.equal(altri().getAttribute('aria-expanded'), 'true', 'l’ora fuori fascia scelta tiene aperti gli altri orari');
    assert.deepEqual(raggiungibili(), ['13:30']);

    altri().clic();
    assert.equal(altri().getAttribute('aria-expanded'), 'false');
    assert.deepEqual(raggiungibili(), ['09:00'], 'la prima ora visibile prende il posto di quella nascosta');
    assert.equal(ora('13:30').getAttribute('aria-pressed'), 'true', 'la scelta non cambia');

    altri().clic();
    assert.deepEqual(raggiungibili(), ['09:00'], 'riaprendo resta un solo punto di tabulazione');
    ora('11:00').focus();
    documento.activeElement.tasto('ArrowRight');
    assert.deepEqual(raggiungibili(), ['11:30'], 'le frecce spostano il punto di tabulazione fra gli altri orari');
    altri().clic();
    assert.deepEqual(raggiungibili(), ['09:00'], 'anche dopo le frecce su un’ora che si nasconde');
});

/*
 * #659, criteri 1, 2 e 4: la logica di OrariAppuntamento separata dal calendario, con l'orologio sempre fermo.
 * Valori limite sugli estremi delle fasce (inizio incluso, fine esclusa) e classi di equivalenza per giorno con
 * fasce, giorno senza fasce, orario passato e futuro, orari presenti, da completare o non disponibili.
 */
const LUNEDI_28 = '2026-12-28';
const MARTEDI_29 = '2026-12-29';
const MERCOLEDI_30 = '2026-12-30';

/** Orologio fermo all'istante UTC indicato. */
const orologioFermo = iso => () => new Date(iso);
const orariAllOra = (adesso = '2026-12-01T08:00:00Z', fasce = FASCE) => new OrariAppuntamento(fasce, orologioFermo(adesso));

test('#659 · il giorno della settimana si ricava dalla data civile: 28/12/2026 è lunedì, 30/12 mercoledì', () => {
    const selettore = orariAllOra();
    assert.deepEqual(selettore.delGiorno(LUNEDI_28).map(f => f.inizio + '–' + f.fine), ['09:00–11:00', '14:00–16:00']);
    assert.deepEqual(selettore.delGiorno(MERCOLEDI_30).map(f => f.inizio + '–' + f.fine), ['09:15–11:30', '21:45–23:15']);
    assert.deepEqual(selettore.delGiorno(MARTEDI_29), []);
    assert.deepEqual(selettore.delGiorno('2027-01-04').map(f => f.inizio), ['09:00', '14:00'], 'lunedì del nuovo anno');
    assert.deepEqual(selettore.delGiorno(''), []);

    const domenica = orariAllOra(undefined, [{ giorno: 7, inizio: '10:00', fine: '12:00' }]);
    assert.equal(domenica.delGiorno('2027-01-03').length, 1, 'la domenica è il giorno 7, non lo 0');
});

test('#659 · le 14:00 sono in fascia; 13:30 e 16:00 sono fuori fascia (la fine è esclusa)', () => {
    const selettore = orariAllOra();
    const casi = {
        '08:59': false, '09:00': true, '10:59': true, '11:00': false, '13:30': false,
        '13:59': false, '14:00': true, '15:59': true, '16:00': false
    };
    for (const [ora, atteso] of Object.entries(casi)) {
        assert.equal(selettore.inFascia(LUNEDI_28, ora), atteso, `lunedì ${ora}`);
        assert.equal(selettore.avviso(`${LUNEDI_28}T${ora}`), atteso ? '' : AVVISO, `avviso lunedì ${ora}`);
    }
});

test('#659 · l’inizio preciso delle 09:15 del mercoledì e la fascia serale oltre le 21:30', () => {
    const selettore = orariAllOra();
    const casi = {
        '09:14': false, '09:15': true, '11:29': true, '11:30': false,
        '21:30': false, '21:44': false, '21:45': true, '23:14': true, '23:15': false
    };
    for (const [ora, atteso] of Object.entries(casi)) {
        assert.equal(selettore.inFascia(MERCOLEDI_30, ora), atteso, `mercoledì ${ora}`);
    }
    const suggeriti = selettore.suggerimenti(MERCOLEDI_30, ['21:30'], null);
    assert.ok(suggeriti.includes('09:15'), 'l’apertura precisa è proposta');
    assert.ok(suggeriti.includes('21:45') && suggeriti.includes('23:00'), 'la sera è proposta');
    assert.ok(!suggeriti.includes('23:30'), 'nessuna mezz’ora dopo la chiusura');
    assert.deepEqual(suggeriti, [...suggeriti].sort(), 'suggerimenti in ordine');
});

test('#659 · in un giorno senza fasce ogni orario è fuori fascia e la descrizione lo dice', () => {
    const selettore = orariAllOra();
    assert.equal(selettore.descrizione(MARTEDI_29), 'Nessuna fascia per questo giorno');
    assert.equal(selettore.inFascia(MARTEDI_29, '10:00'), false);
    assert.equal(selettore.avviso(`${MARTEDI_29}T10:00`), AVVISO);
    assert.equal(selettore.primaUtile(MARTEDI_29, '', ''), null);
    assert.deepEqual(selettore.suggerimenti(MARTEDI_29, ['09:00', '10:00'], '09:30'), ['09:00', '09:30', '10:00'],
        'restano solo la griglia e l’ora scelta');
    assert.equal(selettore.descrizione(LUNEDI_28), '09:00–11:00, 14:00–16:00');
});

test('#659 · gli orari già trascorsi non sono validi e non mostrano l’avviso di fuori fascia', () => {
    // Lunedì 28 dicembre alle 14:00 di Roma.
    const selettore = orariAllOra('2026-12-28T13:00:00Z');
    assert.equal(selettore.valido(`${LUNEDI_28}T13:59`), false);
    assert.equal(selettore.valido(`${LUNEDI_28}T14:00`), true, 'l’istante attuale è ancora ammesso');
    assert.equal(selettore.avviso(`${LUNEDI_28}T10:00`), '', 'un orario passato non riceve l’avviso');
    assert.equal(selettore.avviso(`${LUNEDI_28}T16:30`), AVVISO);
    assert.equal(selettore.valido('2026-12-27T10:00'), false, 'il giorno prima');
});

test('#659 · la prima apertura utile salta gli orari trascorsi e le fasce già chiuse', () => {
    // Alle 10:30 di Roma la mattina del lunedì è ancora aperta.
    assert.equal(orariAllOra('2026-12-28T09:30:00Z').primaUtile(LUNEDI_28, '', ''), '10:30');
    // Ai secondi successivi conta il minuto seguente.
    assert.equal(orariAllOra('2026-12-28T09:30:20Z').primaUtile(LUNEDI_28, '', ''), '10:31');
    // Alle 11:30 la mattina è chiusa: la prima utile è l'apertura del pomeriggio.
    assert.equal(orariAllOra('2026-12-28T10:30:00Z').primaUtile(LUNEDI_28, '', ''), '14:00');
    // Alle 16:30 non resta nulla per quel giorno, ma il lunedì dopo sì.
    const sera = orariAllOra('2026-12-28T15:30:00Z');
    assert.equal(sera.primaUtile(LUNEDI_28, '', ''), null);
    assert.equal(sera.primaUtile('2027-01-04', '', ''), '09:00');
    // Un giorno già passato non ha aperture utili.
    assert.equal(sera.primaUtile('2026-12-21', '', ''), null);
});

test('#659 · il minimo e il massimo del campo limitano la prima apertura, anche a cavallo del mese', () => {
    const selettore = orariAllOra('2026-12-01T08:00:00Z');
    assert.equal(selettore.primaUtile(LUNEDI_28, `${LUNEDI_28}T10:45`, ''), '10:45');
    assert.equal(selettore.primaUtile(LUNEDI_28, `${LUNEDI_28}T11:00`, ''), '14:00');
    assert.equal(selettore.primaUtile(LUNEDI_28, `${LUNEDI_28}T09:00`, `${LUNEDI_28}T08:59`), null, 'massimo prima della fascia');
    assert.equal(selettore.primaUtile(LUNEDI_28, '2026-12-31T23:00', ''), null, 'minimo nel mese successivo');
    assert.equal(selettore.primaUtile('2027-01-04', '2026-12-31T23:00', ''), '09:00');
});

test('#659 · orari da completare o non disponibili: nessun avviso e campo ordinario utilizzabile', () => {
    const daCompletare = orariAllOra(undefined, []);
    const nonDisponibili = orariAllOra(undefined, null);
    assert.equal(daCompletare.stato, 'Orari da completare');
    assert.equal(nonDisponibili.stato, 'Orari non disponibili');
    for (const selettore of [daCompletare, nonDisponibili]) {
        assert.equal(selettore.descrizione(LUNEDI_28), selettore.stato);
        assert.equal(selettore.avviso(`${LUNEDI_28}T13:30`), '', 'nessun avviso senza orari dichiarati');
        assert.equal(selettore.inFascia(LUNEDI_28, '14:00'), false);
        assert.equal(selettore.primaUtile(LUNEDI_28, '', ''), null);
        assert.equal(selettore.valido('2026-12-28T13:30'), true, 'l’orario resta selezionabile');
    }
});

test('#659 · un minuto che a Roma non esiste per il cambio d’ora non è valido', () => {
    const selettore = orariAllOra('2026-01-01T00:00:00Z');
    assert.equal(selettore.valido('2026-03-29T02:30'), false, 'ora saltata il 29 marzo 2026');
    assert.equal(selettore.valido('2026-03-29T03:00'), true);
    assert.equal(selettore.valido('2026-10-25T02:30'), true, 'ora ripetuta il 25 ottobre 2026');
    assert.equal(selettore.valido('non è una data'), false);
});
