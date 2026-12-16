/*
 * Sezione «Appuntamento» della pagina della richiesta (#400): da un lato il modulo per proporre, sempre aperto finché
 * la parte può proporre, dall'altro il tagliando della proposta da accettare; l'assenso non è la conferma, che il Banco
 * dà con o senza proposta accettata; proposte sostituite, conflitti e errori sui campi. Il DOM è quello minimo condiviso
 * dai test.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { sostituisciGlobale } from './supporto/ambiente.mjs';
import { creaCampoData, creaDocumento } from './supporto/documento-componenti.mjs';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';
import { preparaAccordo } from '../../main/resources/static/js/accordo.js';
import {
    bollinoProposta, corpoProposta, descriviProposta, etichettaProponi, notaAccordo, passoPerLaParte, propostaCorrente,
    quandoRelativo, riportaNellAccordo, ScambioProposte, statoPerLaParte, testaDaAccettare
} from '../../main/resources/static/js/proposte-appuntamento.js';

const RICHIESTA = '7d3c2f1e-0000-4000-8000-000000000001';
/** Il giorno dopo l'invio delle proposte di prova: «ieri» per la proposta, «oggi» per l'assenso. */
const ADESSO = new Date('2030-03-02T10:00:00Z');
const URL_PROPOSTE = `/api/richieste/${RICHIESTA}/proposte`;

function installaDocumento(t, nodi = {}) {
    const documento = {
        activeElement: null,
        createElement: tag => new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) }),
        getElementById: id => nodi[id] ?? null
    };
    return sostituisciGlobale(t, 'document', documento);
}

const proposta = (numero, autore, stato = 'IN_ATTESA', extra = {}) => ({
    numero, autore, stato, modalita: 'IN_PRESENZA', dataOra: '2030-03-14T09:30:00Z', luogo: 'Sede di via Roma 1',
    preferenze: null, propostaIl: '2030-03-01T08:00:00Z', accettataIl: stato === 'ACCETTATA' ? '2030-03-02T08:00:00Z' : null,
    ...extra
});

/** Revisione come la calcola il server: 2n - 1 con la proposta n in attesa, 2n se accettata, 0 senza proposte. */
function revisioneDi(proposte) {
    const corrente = proposte.find(voce => voce.stato !== 'SUPERATA');
    if (!corrente) return 0;
    return 2 * corrente.numero - (corrente.stato === 'ACCETTATA' ? 0 : 1);
}

const trattativa = (parte, proposte = [], azioni = [], extra = {}) => ({
    richiestaId: RICHIESTA, parte, aperta: true, modalita: 'IN_PRESENZA', revisione: revisioneDi(proposte), proposte,
    azioni, ...extra
});

/** Campo di modulo con il suo nome, come lo restituisce form.elements.namedItem. */
function campo(nome, tag = 'input') {
    const nodo = new NodoFinto(tag, { id: 'campo-' + nome });
    nodo.name = nome;
    const etichetta = new NodoFinto('label');
    etichetta.append(nodo);
    return { nodo, etichetta };
}

function modulo(nomi) {
    const form = new NodoFinto('form');
    const campi = Object.fromEntries(nomi.map(nome => [nome, campo(nome, nome === 'preferenze' ? 'textarea' : 'input')]));
    const fieldset = new NodoFinto('fieldset');
    const invio = new NodoFinto('div', { classe: 'form-submit' });
    fieldset.append(...Object.values(campi).map(({ etichetta }) => etichetta), invio);
    form.append(fieldset);
    form.elements = { namedItem: nome => campi[nome]?.nodo ?? null };
    return { form, campi };
}

/** Sezione completa, come la scrive il template, e un server finto che risponde in ordine. */
function sezione(t, risposte, { accordo = null } = {}) {
    const { form, campi } = modulo(['dataOra', 'luogo', 'preferenze']);
    form.hidden = true;
    const nodi = {
        'proposta-corrente': new NodoFinto('div'), 'proposte-azioni': new NodoFinto('div'), 'form-proposta': form,
        'proposta-legenda': new NodoFinto('legend'), 'proposta-modalita': new NodoFinto('p'),
        'proposta-campo-luogo': new NodoFinto('label'), 'esito-proposte': new NodoFinto('p'),
        'proposte-precedenti': new NodoFinto('details'), 'proposte-aggiorna': new NodoFinto('button'),
        'coordinamento-esito': new NodoFinto('p'), 'form-accordo': accordo,
        'titolo-da-accettare': new NodoFinto('h3'), 'nota-da-accettare': new NodoFinto('p')
    };
    nodi['proposte-precedenti'].append(new NodoFinto('summary'), new NodoFinto('ol'));
    const documento = installaDocumento(t, nodi);
    const chiamate = [];
    const leggi = async (url, opzioni = {}) => {
        chiamate.push({ url, metodo: opzioni.method ?? 'GET', corpo: opzioni.body });
        const risposta = risposte.shift();
        if (risposta instanceof Error) throw risposta;
        return structuredClone(risposta);
    };
    // I due lati e il divisore «oppure» prima della conferma del Banco, come nel template.
    const sezioneNodo = new NodoFinto('section');
    const latoProponi = new NodoFinto('section', { classe: 'lato-proponi' });
    const oppure = new NodoFinto('p', { classe: 'oppure' });
    latoProponi.append(form);
    sezioneNodo.append(latoProponi, oppure);
    const scambio = new ScambioProposte(sezioneNodo, RICHIESTA, { leggi, documento, adesso: () => ADESSO });
    const pulsanti = () => nodi['proposte-azioni'].children.map(nodo => nodo.textContent);
    const pulsante = testo => nodi['proposte-azioni'].children.find(nodo => nodo.textContent === testo);
    return { scambio, nodi, campi, chiamate, pulsanti, pulsante, sezioneNodo, latoProponi, oppure };
}

/**
 * Modulo «Conferma tu l’appuntamento» del Banco: data e luogo scritti dal Banco o riportati dalla proposta accettata,
 * con il suo istante esatto e il riepilogo di quella proposta; referente o link, invio e nota.
 */
function moduloAccordo() {
    const { form, campi } = modulo(['modalita', 'istante', 'dataOra', 'luogo']);
    const quando = Object.assign(new NodoFinto('fieldset', { id: 'accordo-quando' }), { hidden: true });
    const campoLuogo = new NodoFinto('label', { id: 'accordo-campo-luogo' });
    quando.append(campoLuogo);
    const referente = Object.assign(new NodoFinto('fieldset', { id: 'accordo-referente' }), { hidden: true, disabled: true });
    const link = Object.assign(new NodoFinto('fieldset', { id: 'accordo-link' }), { hidden: true, disabled: true });
    const invio = Object.assign(new NodoFinto('button', { id: 'conferma-accordo' }), { type: 'submit' });
    invio.setAttribute('aria-disabled', 'true');
    const nota = new NodoFinto('p', { id: 'accordo-nota' });
    const dallaProposta = Object.assign(new NodoFinto('p', { id: 'accordo-dalla-proposta' }), { hidden: true });
    form.append(quando, dallaProposta, referente, link, invio, nota);
    return { form, campi, quando, campoLuogo, dallaProposta, referente, link, invio, nota };
}

/** I dati che il modulo invierebbe, come Object.fromEntries(new FormData(form)) nella pagina. */
const datiAccordo = campi => Object.fromEntries(Object.entries(campi).map(([nome, { nodo }]) => [nome, nodo.value ?? '']));

test('la proposta corrente è la più recente non sostituita; l’etichetta dice che cosa si propone', () => {
    assert.equal(propostaCorrente(trattativa('BANCO')), null);
    assert.equal(propostaCorrente(trattativa('BANCO', [proposta(1, 'BANCO', 'SUPERATA')])), null);
    assert.equal(propostaCorrente(trattativa('BANCO', [proposta(2, 'EROGATORE'), proposta(1, 'BANCO', 'SUPERATA')])).numero, 2);

    assert.equal(etichettaProponi(trattativa('BANCO')), 'Proponi data e luogo');
    assert.equal(etichettaProponi(trattativa('BANCO', [proposta(1, 'BANCO')])), 'Cambia data o luogo');
    assert.equal(etichettaProponi(trattativa('EROGATORE', [proposta(1, 'BANCO')])), 'Proponi un’alternativa');
    assert.equal(etichettaProponi(trattativa('EROGATORE', [proposta(1, 'BANCO', 'ACCETTATA')])), 'Proponi un’altra data');
});

test('l’assenso non è presentato come conferma: per l’erogatore la conferma resta del Banco', () => {
    assert.equal(statoPerLaParte(proposta(1, 'BANCO'), 'BANCO'), 'in attesa dell’assenso');
    assert.equal(statoPerLaParte(proposta(2, 'EROGATORE'), 'EROGATORE'), 'in attesa della risposta del Banco');
    assert.equal(statoPerLaParte(proposta(1, 'BANCO'), 'EROGATORE'), 'attende la tua risposta');
    assert.equal(statoPerLaParte(proposta(1, 'BANCO', 'ACCETTATA'), 'EROGATORE'), 'lo fissa il Banco confermandolo');
    assert.equal(statoPerLaParte(proposta(2, 'EROGATORE', 'ACCETTATA'), 'BANCO'), 'conferma l’appuntamento per fissarlo');
});

test('il prossimo passo dice a chi guarda che cosa fare ora', () => {
    assert.equal(passoPerLaParte(trattativa('BANCO')),
        'Proponi data e luogo all’erogatore, o conferma tu l’appuntamento se vi siete già accordati.');
    assert.equal(passoPerLaParte(trattativa('EROGATORE')), 'Il Banco non ha ancora proposto un appuntamento.');
    assert.equal(passoPerLaParte(trattativa('BANCO', [proposta(1, 'BANCO')])),
        'Aspetta l’assenso dell’erogatore, o conferma tu l’appuntamento.');
    assert.equal(passoPerLaParte(trattativa('EROGATORE', [proposta(2, 'EROGATORE')])), 'Aspetta la risposta del Banco.');
    assert.equal(passoPerLaParte(trattativa('BANCO', [proposta(2, 'EROGATORE')])),
        'L’erogatore propone una data: dai l’assenso, proponine un’altra o conferma tu l’appuntamento.');
    assert.match(passoPerLaParte(trattativa('EROGATORE', [proposta(1, 'BANCO')])), /dai l’assenso o proponi un’alternativa/);
    assert.equal(passoPerLaParte(trattativa('BANCO', [proposta(2, 'EROGATORE', 'ACCETTATA')])),
        'C’è l’assenso: aggiungi il referente sul posto e conferma l’appuntamento.');
    assert.equal(passoPerLaParte(trattativa('EROGATORE', [proposta(1, 'BANCO', 'ACCETTATA')])),
        'Assenso registrato: l’appuntamento è fissato quando il Banco lo conferma.');
});

test('il lato della proposta da accettare dice di chi è la proposta e che cosa manca', () => {
    assert.deepEqual(testaDaAccettare(trattativa('BANCO')),
        { titolo: 'Proposta da accettare', nota: 'Qui arriva la proposta dell’erogatore, se ne invia una.' });
    assert.deepEqual(testaDaAccettare(trattativa('EROGATORE')),
        { titolo: 'Proposta da accettare', nota: 'Qui arriva la proposta del Banco.' });
    assert.deepEqual(testaDaAccettare(trattativa('BANCO', [proposta(2, 'EROGATORE')])),
        { titolo: 'Proposta da accettare', nota: 'L’erogatore propone questa data: dai l’assenso per fissarla.' });
    assert.deepEqual(testaDaAccettare(trattativa('EROGATORE', [proposta(1, 'BANCO')])),
        { titolo: 'Proposta da accettare', nota: 'Il Banco propone questa data: dai l’assenso se ti va bene.' });
    assert.deepEqual(testaDaAccettare(trattativa('BANCO', [proposta(1, 'BANCO')])),
        { titolo: 'La tua proposta', nota: 'Aspetta l’assenso dell’erogatore, o conferma tu l’appuntamento qui sotto.' });
    assert.deepEqual(testaDaAccettare(trattativa('EROGATORE', [proposta(2, 'EROGATORE')])),
        { titolo: 'La tua proposta', nota: 'Aspetta la risposta del Banco.' });
    assert.deepEqual(testaDaAccettare(trattativa('BANCO', [proposta(2, 'EROGATORE', 'ACCETTATA')])),
        { titolo: 'Proposta accettata', nota: 'C’è l’assenso: conferma l’appuntamento qui sotto.' });
    assert.deepEqual(testaDaAccettare(trattativa('EROGATORE', [proposta(1, 'BANCO', 'ACCETTATA')])),
        { titolo: 'Proposta accettata', nota: 'Il Banco fissa l’appuntamento confermandolo.' });
});

test('la conferma del Banco dice che si può dare anche senza assenso, e con l’assenso che manca solo il referente', () => {
    const alTelefono = 'per esempio se vi siete già accordati al telefono.';
    assert.equal(notaAccordo(null, null), 'Puoi fissarlo quando vuoi, anche senza una proposta accettata: ' + alTelefono);
    assert.equal(notaAccordo(proposta(1, 'BANCO'), null),
        'Puoi fissarlo quando vuoi, anche senza una proposta accettata: ' + alTelefono);
    assert.equal(notaAccordo(proposta(2, 'EROGATORE'), null),
        'Puoi fissarlo anche senza dare l’assenso alla proposta: ' + alTelefono);
    const accettata = proposta(2, 'EROGATORE', 'ACCETTATA');
    assert.equal(notaAccordo(accettata, accettata), 'L’erogatore ha dato l’assenso: aggiungi il referente sul posto e conferma.');
});

test('l’ora relativa segue i giorni del calendario di Roma', () => {
    const adesso = new Date('2026-12-05T10:00:00Z');
    assert.equal(quandoRelativo('2026-12-05T08:41:00Z', adesso), 'oggi alle 09:41');
    assert.equal(quandoRelativo('2026-12-04T17:02:00Z', adesso), 'ieri alle 18:02');
    assert.equal(quandoRelativo('2026-12-03T10:15:00Z', adesso), 'il 3 dic alle 11:15');
    // alle 23:30 del 4 a Roma è già il 4 sera, anche se in UTC è ancora il 4: il giorno dopo, all'01:30, è «ieri»
    assert.equal(quandoRelativo('2026-12-04T22:30:00Z', new Date('2026-12-05T00:30:00Z')), 'ieri alle 23:30');
    assert.equal(quandoRelativo(null, adesso), '');
    assert.equal(quandoRelativo('non è una data', adesso), '');
});

test('il tagliando mette in evidenza la data e separa il nome del luogo dall’indirizzo', t => {
    installaDocumento(t);
    const biglietto = descriviProposta(proposta(3, 'BANCO', 'IN_ATTESA',
        { luogo: 'Sede OPT 259, via Toledo 112, Napoli', preferenze: 'Ingresso dal cortile' }), 'BANCO', ADESSO);

    assert.equal(biglietto.dataset.stato, 'IN_ATTESA');
    assert.equal(biglietto.querySelector('.tagliando-giorno').textContent, '14');
    assert.equal(biglietto.querySelector('.tagliando-matrice').textContent, 'giovedì14marzo 2030ore 10:30');
    assert.equal(biglietto.querySelector('.bollino').textContent, 'In attesa di risposta');
    assert.equal(biglietto.querySelector('.proposta-autore').textContent, 'La tua proposta · n. 3');
    assert.equal(biglietto.querySelector('.biglietto-luogo').textContent, 'Sede OPT 259');
    assert.match(biglietto.textContent, /via Toledo 112, Napoli/);
    assert.match(biglietto.textContent, /Preferenze: Ingresso dal cortile/);
    assert.equal(biglietto.querySelector('.proposta-stato').textContent, 'Inviata ieri alle 09:00 · in attesa dell’assenso');

    const remota = descriviProposta(proposta(4, 'EROGATORE', 'ACCETTATA', { modalita: 'A_DISTANZA', luogo: null }),
        'BANCO', ADESSO);
    assert.equal(remota.querySelector('.biglietto-luogo').textContent, 'A distanza');
    assert.equal(remota.querySelector('.proposta-autore').textContent, 'Proposta dell’erogatore · n. 4');
    assert.equal(remota.querySelector('.proposta-stato').textContent,
        'Assenso oggi alle 09:00 · conferma l’appuntamento per fissarlo');
    assert.equal(remota.querySelector('.bollino').textContent, 'Assenso dato');
    assert.ok(remota.querySelector('.bollino').classList.contains('bollino-ok'));
});

test('il bollino dice lo stato della proposta a chi guarda', () => {
    assert.equal(bollinoProposta(proposta(1, 'BANCO'), 'EROGATORE').testo, 'Aspetta il tuo assenso');
    assert.equal(bollinoProposta(proposta(1, 'BANCO'), 'BANCO').testo, 'In attesa di risposta');
    assert.equal(bollinoProposta(proposta(2, 'EROGATORE', 'ACCETTATA'), 'EROGATORE').testo, 'Assenso dato');
});

test('il comando rimanda la revisione letta, con il luogo solo in presenza e le preferenze se scritte', () => {
    const valori = { dataOra: '2030-03-14T10:30', luogo: 'Sede', preferenze: '  ' };
    assert.deepEqual(corpoProposta(trattativa('BANCO'), valori),
        { revisione: 0, modalita: 'IN_PRESENZA', dataOra: '2030-03-14T10:30', luogo: 'Sede' });
    assert.deepEqual(corpoProposta(trattativa('EROGATORE', [proposta(3, 'BANCO')]), { ...valori, preferenze: 'Mattina' }),
        { revisione: 5, modalita: 'IN_PRESENZA', dataOra: '2030-03-14T10:30', luogo: 'Sede', preferenze: 'Mattina' });
    // con la proposta accettata la revisione cambia: una vista che non ha visto l'assenso non la rimanda uguale
    assert.equal(corpoProposta(trattativa('BANCO', [proposta(3, 'BANCO', 'ACCETTATA')]), valori).revisione, 6);
    assert.deepEqual(corpoProposta(trattativa('BANCO', [], [], { modalita: 'A_DISTANZA' }), valori),
        { revisione: 0, modalita: 'A_DISTANZA', dataOra: '2030-03-14T10:30' });
});

test('il Banco senza proposte trova il modulo aperto; l’erogatore vede la proposta, l’assenso e l’alternativa', async t => {
    const banco = sezione(t, [trattativa('BANCO', [], ['PROPONI'])]);
    await banco.scambio.rileggi();
    assert.deepEqual(banco.pulsanti(), []);
    assert.equal(banco.nodi['proposte-azioni'].hidden, true);
    assert.equal(banco.nodi['form-proposta'].hidden, false, 'il modulo è aperto senza un pulsante che lo apra');
    assert.equal(banco.nodi['proposta-legenda'].textContent, 'Proponi data e luogo');
    assert.match(banco.nodi['proposta-corrente'].textContent, /Nessuna proposta inviata/);
    assert.match(banco.nodi['proposta-corrente'].textContent, /Data da proporre/);
    assert.match(banco.nodi['proposta-corrente'].textContent, /Da proporre/);
    assert.equal(banco.nodi['proposte-precedenti'].hidden, true);
    assert.equal(banco.nodi['coordinamento-esito'].textContent,
        'Proponi data e luogo all’erogatore, o conferma tu l’appuntamento se vi siete già accordati.');
    assert.equal(banco.latoProponi.hidden, false);
    assert.equal(banco.nodi['titolo-da-accettare'].textContent, 'Proposta da accettare');
    assert.equal(banco.nodi['nota-da-accettare'].textContent, 'Qui arriva la proposta dell’erogatore, se ne invia una.');

    const erogatore = sezione(t, [trattativa('EROGATORE',
        [proposta(2, 'BANCO', 'IN_ATTESA', { preferenze: 'Ingresso dal cortile' }), proposta(1, 'BANCO', 'SUPERATA')],
        ['PROPONI', 'ASSENTI'])]);
    await erogatore.scambio.rileggi();
    assert.deepEqual(erogatore.pulsanti(), ['Dai l’assenso']);
    assert.equal(erogatore.nodi['proposta-legenda'].textContent, 'Proponi un’alternativa');
    assert.equal(erogatore.nodi['nota-da-accettare'].textContent, 'Il Banco propone questa data: dai l’assenso se ti va bene.');
    const corrente = erogatore.nodi['proposta-corrente'].textContent;
    assert.match(corrente, /Proposta del Banco · n\. 2/);
    assert.match(corrente, /Sede di via Roma 1/);
    assert.match(corrente, /Ingresso dal cortile/);
    assert.match(corrente, /Ricevuta ieri alle 09:00 · attende la tua risposta/);
    assert.equal(erogatore.nodi['proposte-precedenti'].hidden, false);
    assert.equal(erogatore.nodi['proposte-precedenti'].querySelector('summary').textContent, 'Proposte precedenti (1)');
    assert.match(erogatore.nodi['proposte-precedenti'].querySelector('ol').textContent, /n\. 1 .* sostituita/);
    assert.deepEqual(erogatore.chiamate, [{ url: URL_PROPOSTE, metodo: 'GET', corpo: undefined }]);
});

test('l’assenso va alla proposta corrente e la sezione ricorda che la conferma spetta al Banco', async t => {
    const prima = trattativa('EROGATORE', [proposta(1, 'BANCO')], ['PROPONI', 'ASSENTI']);
    const dopo = trattativa('EROGATORE', [proposta(1, 'BANCO', 'ACCETTATA')], ['PROPONI']);
    const { scambio, nodi, chiamate, pulsanti, pulsante } = sezione(t, [prima, dopo]);
    await scambio.rileggi();

    await pulsante('Dai l’assenso').dispatch('click');

    assert.deepEqual(chiamate.at(-1), { url: URL_PROPOSTE + '/1/assenso', metodo: 'POST', corpo: undefined });
    assert.equal(nodi['esito-proposte'].textContent, '', 'nessun testo di conferma: lo dice la sezione');
    assert.equal(nodi['coordinamento-esito'].textContent,
        'Assenso registrato: l’appuntamento è fissato quando il Banco lo conferma.');
    assert.doesNotMatch(nodi['esito-proposte'].textContent, /confermato/);
    assert.deepEqual(pulsanti(), [], 'niente secondo assenso');
    assert.equal(nodi['proposta-legenda'].textContent, 'Proponi un’altra data');
    assert.match(nodi['proposta-corrente'].textContent, /Assenso oggi alle 09:00 · lo fissa il Banco confermandolo/);
    assert.match(nodi['coordinamento-esito'].textContent, /fissato quando il Banco lo conferma/);
    assert.equal(nodi['titolo-da-accettare'].textContent, 'Proposta accettata');
});

test('la controproposta parte dai valori correnti, segue la modalità dell’assegnazione e il modulo resta aperto', async t => {
    const prima = trattativa('EROGATORE', [proposta(1, 'BANCO')], ['PROPONI', 'ASSENTI']);
    const dopo = trattativa('EROGATORE', [proposta(2, 'EROGATORE', 'IN_ATTESA', { dataOra: '2030-03-15T10:00:00Z' }),
        proposta(1, 'BANCO', 'SUPERATA')], ['PROPONI']);
    const { scambio, nodi, campi, chiamate } = sezione(t, [prima, dopo]);
    await scambio.rileggi();

    assert.equal(nodi['form-proposta'].hidden, false);
    assert.equal(nodi['proposta-modalita'].hidden, true, 'in presenza la modalità non ha bisogno di una nota');
    assert.equal(campi.dataOra.nodo.value, '2030-03-14T10:30', 'data e ora in ora di Roma');
    assert.equal(campi.dataOra.nodo.min, '2030-03-02T11:00', 'non si propone nel passato');
    assert.equal(campi.luogo.nodo.value, 'Sede di via Roma 1');
    assert.equal(campi.luogo.nodo.required, true);
    assert.equal(nodi['proposta-campo-luogo'].hidden, false);

    campi.dataOra.nodo.value = '2030-03-15T11:00';
    campi.preferenze.nodo.value = 'Di mattina';
    await nodi['form-proposta'].dispatch('submit');

    assert.deepEqual(chiamate.at(-1), { url: URL_PROPOSTE, metodo: 'POST', corpo: { revisione: 1, modalita: 'IN_PRESENZA',
        dataOra: '2030-03-15T11:00', luogo: 'Sede di via Roma 1', preferenze: 'Di mattina' } });
    assert.equal(nodi['form-proposta'].hidden, false, 'si può ancora cambiare data o luogo');
    assert.equal(nodi['proposta-legenda'].textContent, 'Cambia data o luogo');
    assert.equal(nodi['esito-proposte'].textContent, '', 'la proposta inviata si vede già nella sezione');
    assert.match(nodi['proposta-corrente'].textContent, /La tua proposta · n\. 2/);
    assert.equal(campi.dataOra.nodo.value, '2030-03-15T11:00', 'il modulo riparte dalla nuova proposta');
    assert.equal(campi.preferenze.nodo.value, '');
});

test('una rilettura con la stessa proposta non cancella quello che si sta scrivendo', async t => {
    const vista = trattativa('BANCO', [proposta(1, 'BANCO')], ['PROPONI']);
    const { scambio, campi } = sezione(t, [vista, vista]);
    await scambio.rileggi();
    campi.luogo.nodo.value = 'Sede nuova';
    campi.preferenze.nodo.value = 'Citofono 3';

    await scambio.rileggi();

    assert.equal(campi.luogo.nodo.value, 'Sede nuova');
    assert.equal(campi.preferenze.nodo.value, 'Citofono 3');
});

test('a distanza il luogo non si chiede e non si invia', async t => {
    const remota = trattativa('BANCO', [], ['PROPONI'], { modalita: 'A_DISTANZA' });
    const { scambio, nodi, campi, chiamate } = sezione(t, [remota, remota]);
    await scambio.rileggi();

    assert.equal(nodi['proposta-campo-luogo'].hidden, true);
    assert.equal(nodi['proposta-modalita'].hidden, false);
    assert.match(nodi['proposta-modalita'].textContent, /a distanza, come prevede l’assegnazione/);
    assert.equal(campi.luogo.nodo.disabled, true);
    assert.equal(campi.luogo.nodo.required, false);
    campi.dataOra.nodo.value = '2030-03-15T11:00';
    await nodi['form-proposta'].dispatch('submit');
    assert.deepEqual(chiamate.at(-1).corpo, { revisione: 0, modalita: 'A_DISTANZA', dataOra: '2030-03-15T11:00' });
});

test('dopo un conflitto lo scambio si rilegge: la proposta superata non resta accettabile', async t => {
    const vista = trattativa('EROGATORE', [proposta(1, 'BANCO')], ['PROPONI', 'ASSENTI']);
    const cambiata = trattativa('EROGATORE', [proposta(2, 'BANCO'), proposta(1, 'BANCO', 'SUPERATA')], ['PROPONI', 'ASSENTI']);
    const conflitto = new ErroreHttp(409, { codice: 'CONFLICT', messaggio: 'Il comando è in conflitto con i dati già registrati' });
    const { scambio, nodi, chiamate, pulsante } = sezione(t, [vista, conflitto, cambiata]);
    await scambio.rileggi();

    await pulsante('Dai l’assenso').dispatch('click');

    assert.deepEqual(chiamate.map(({ url, metodo }) => metodo + ' ' + url),
        ['GET ' + URL_PROPOSTE, 'POST ' + URL_PROPOSTE + '/1/assenso', 'GET ' + URL_PROPOSTE]);
    assert.match(nodi['esito-proposte'].textContent, /la proposta è appena cambiata/i);
    assert.ok(nodi['esito-proposte'].classList.contains('picus-errore'));
    assert.match(nodi['proposta-corrente'].textContent, /n\. 2/);
    assert.equal(pulsante('Dai l’assenso').disabled, false, 'si può rispondere alla proposta aggiornata');
});

test('gli errori sui campi restano accanto ai campi e il modulo resta aperto', async t => {
    const vista = trattativa('BANCO', [], ['PROPONI']);
    const errore = new ErroreHttp(400, { codice: 'BAD_REQUEST', messaggio: 'Controlla i campi della richiesta',
        campi: { dataOra: 'Indica una data e un orario non ancora passati' } });
    const { scambio, nodi, campi } = sezione(t, [vista, errore]);
    await scambio.rileggi();
    campi.dataOra.nodo.value = '2020-01-01T10:00';

    await nodi['form-proposta'].dispatch('submit');

    assert.equal(nodi['form-proposta'].hidden, false);
    assert.equal(campi.dataOra.nodo.getAttribute('aria-invalid'), 'true');
    assert.match(campi.dataOra.etichetta.textContent, /non ancora passati/);
    assert.equal(nodi['esito-proposte'].textContent, 'Controlla i campi della richiesta');
    assert.equal(nodi['form-proposta'].querySelector('fieldset').disabled, false);
});

test('se le preferenze non si possono oscurare il modulo resta compilato e propone di inviare senza', async t => {
    const vista = trattativa('BANCO', [], ['PROPONI']);
    const messaggio = 'Non riusciamo a inviare la proposta in questo momento: riprova tra qualche minuto';
    const errore = new ErroreHttp(503, { codice: 'PREFERENZE_NON_REGISTRABILI', messaggio });
    const { scambio, nodi, campi } = sezione(t, [vista, errore]);
    await scambio.rileggi();
    campi.dataOra.nodo.value = '2030-03-15T11:00';
    campi.preferenze.nodo.value = 'Citofonare a Mario Rossi';

    await nodi['form-proposta'].dispatch('submit');

    assert.equal(nodi['esito-proposte'].textContent, messaggio);
    assert.equal(campi.preferenze.nodo.value, 'Citofonare a Mario Rossi', 'quello che si è scritto resta');
    assert.equal(campi.preferenze.nodo.getAttribute('aria-invalid'), 'true');
    assert.match(campi.preferenze.etichetta.textContent, /inviare la proposta senza preferenze/);
    assert.equal(nodi['form-proposta'].querySelector('fieldset').disabled, false);
});

test('un altro 503 non propone di togliere le preferenze', async t => {
    const vista = trattativa('BANCO', [], ['PROPONI']);
    const errore = new ErroreHttp(503, { codice: 'SERVICE_UNAVAILABLE', messaggio: 'Servizio non disponibile' });
    const { scambio, nodi, campi } = sezione(t, [vista, errore]);
    await scambio.rileggi();
    campi.dataOra.nodo.value = '2030-03-15T11:00';

    await nodi['form-proposta'].dispatch('submit');

    assert.equal(nodi['esito-proposte'].textContent, 'Servizio non disponibile');
    assert.equal(campi.preferenze.nodo.getAttribute('aria-invalid'), null);
    assert.doesNotMatch(campi.preferenze.etichetta.textContent, /senza preferenze/);
});

test('con la richiesta non più in programmazione lo scambio è chiuso e non offre azioni', async t => {
    const chiusa = trattativa('BANCO', [proposta(1, 'BANCO', 'ACCETTATA')], [], { aperta: false, modalita: null });
    const { scambio, nodi, pulsanti, latoProponi } = sezione(t, [chiusa]);
    await scambio.rileggi();
    assert.deepEqual(pulsanti(), []);
    assert.equal(nodi['proposte-azioni'].hidden, true);
    assert.equal(nodi['form-proposta'].hidden, true);
    assert.equal(latoProponi.hidden, true, 'senza proposte possibili resta solo il tagliando');
    assert.match(nodi['proposta-corrente'].textContent, /le proposte sono chiuse/);
    assert.equal(nodi['coordinamento-esito'].textContent, '', 'il passo resta quello della pagina');
});

test('una lettura non riuscita mostra l’errore e, a sessione scaduta, il collegamento per accedere', async t => {
    const { scambio, nodi } = sezione(t, [new ErroreHttp(401, null)]);
    assert.equal(await scambio.rileggi(), false);
    assert.match(nodi['esito-proposte'].textContent, /Accedi di nuovo/);
    assert.doesNotMatch(nodi['proposta-corrente'].textContent, /Caricamento/);
    assert.match(nodi['proposta-corrente'].textContent, /Proposte non disponibili/);
});

test('una rilettura non riuscita lascia in vista l’ultimo scambio letto', async t => {
    const { scambio, nodi } = sezione(t, [trattativa('EROGATORE', [proposta(1, 'BANCO')], ['ASSENTI', 'PROPONI']),
        new ErroreHttp(500, null)]);
    assert.equal(await scambio.rileggi(), true);
    assert.equal(await scambio.rileggi(), false);
    assert.doesNotMatch(nodi['proposta-corrente'].textContent, /non disponibili/);
    assert.match(nodi['proposta-corrente'].textContent, /via Roma/);
});

test('la proposta accettata si riporta nell’accordo: istante esatto, modalità e luogo, nient’altro', t => {
    installaDocumento(t);
    const { form, campi } = modulo(['modalita', 'istante', 'dataOra', 'luogo', 'nomeReferente', 'link']);
    campi.nomeReferente.nodo.value = 'Anna';

    assert.equal(riportaNellAccordo(proposta(2, 'EROGATORE', 'ACCETTATA'), form), true);

    assert.equal(campi.modalita.nodo.value, 'IN_PRESENZA');
    assert.equal(campi.istante.nodo.value, '2030-03-14T09:30:00Z');
    assert.equal(campi.dataOra.nodo.value, '2030-03-14T10:30');
    assert.equal(campi.luogo.nodo.value, 'Sede di via Roma 1');
    assert.equal(campi.nomeReferente.nodo.value, 'Anna', 'il referente resta quello scritto dal Banco');
    assert.equal(globalThis.document.activeElement, null, 'il fuoco non si sposta');
    assert.equal(riportaNellAccordo(proposta(2, 'EROGATORE', 'ACCETTATA'), null), false);
});

test('il Banco conferma l’accordo anche senza assenso, scrivendo data e luogo concordati (#479)', async t => {
    const attesa = moduloAccordo();
    const inAttesa = sezione(t, [trattativa('BANCO', [proposta(1, 'BANCO')], ['PROPONI']),
        trattativa('BANCO', [proposta(1, 'BANCO')], ['PROPONI'])], { accordo: attesa.form });
    await inAttesa.scambio.rileggi();
    assert.equal(attesa.form.hidden, false);
    assert.equal(attesa.invio.hasAttribute('aria-disabled'), false, 'la conferma non aspetta l’assenso');
    assert.equal(attesa.quando.hidden, false, 'data e luogo si scrivono nel modulo');
    assert.equal(attesa.campoLuogo.hidden, false);
    assert.equal(attesa.nota.hidden, false);
    assert.equal(attesa.nota.textContent,
        'Puoi fissarlo quando vuoi, anche senza una proposta accettata: per esempio se vi siete già accordati al telefono.');
    assert.equal(attesa.dallaProposta.hidden, true);
    assert.equal(inAttesa.oppure.hidden, false, 'la conferma è un’alternativa alla proposta');
    assert.deepEqual([attesa.referente.hidden, attesa.referente.disabled], [false, false]);
    assert.deepEqual([attesa.link.hidden, attesa.link.disabled], [true, true]);
    assert.deepEqual(datiAccordo(attesa.campi), { modalita: 'IN_PRESENZA', istante: '', dataOra: '', luogo: '' },
        'la proposta ancora in attesa non riempie il modulo');
    assert.equal(attesa.campi.dataOra.nodo.min, '2030-03-02T11:00');

    attesa.campi.dataOra.nodo.value = '2030-04-01T10:00';
    attesa.campi.luogo.nodo.value = 'Sede concordata';
    await inAttesa.scambio.rileggi();
    assert.equal(attesa.campi.dataOra.nodo.value, '2030-04-01T10:00', 'una rilettura non cancella quello che si scrive');
    assert.equal(attesa.campi.luogo.nodo.value, 'Sede concordata');

    const daAssentire = moduloAccordo();
    const ricevuta = sezione(t, [trattativa('BANCO', [proposta(2, 'EROGATORE')], ['PROPONI', 'ASSENTI'])],
        { accordo: daAssentire.form });
    await ricevuta.scambio.rileggi();
    assert.equal(daAssentire.invio.hasAttribute('aria-disabled'), false);
    assert.equal(daAssentire.nota.textContent,
        'Puoi fissarlo anche senza dare l’assenso alla proposta: per esempio se vi siete già accordati al telefono.');

    const senzaProposte = moduloAccordo();
    const distanza = sezione(t, [trattativa('BANCO', [], ['PROPONI'], { modalita: 'A_DISTANZA' })],
        { accordo: senzaProposte.form });
    await distanza.scambio.rileggi();
    assert.equal(senzaProposte.invio.hasAttribute('aria-disabled'), false);
    assert.equal(senzaProposte.quando.hidden, false);
    assert.equal(senzaProposte.campoLuogo.hidden, true, 'a distanza il luogo non serve');
    assert.deepEqual([senzaProposte.link.hidden, senzaProposte.referente.hidden], [false, true]);
    assert.equal(senzaProposte.campi.modalita.nodo.value, 'A_DISTANZA', 'la modalità è quella dell’assegnazione');

    const chiuso = moduloAccordo();
    const chiusa = sezione(t, [trattativa('BANCO', [proposta(1, 'BANCO', 'ACCETTATA')], [], { aperta: false })],
        { accordo: chiuso.form });
    await chiusa.scambio.rileggi();
    assert.equal(chiuso.form.hidden, true);
    assert.equal(chiuso.invio.getAttribute('aria-disabled'), 'true');
});

test('con l’assenso la conferma usa la proposta accettata e il suo istante esatto (#480)', async t => {
    // Le 2:30:45 della seconda occorrenza del 31 ottobre 2027, già in ora solare: la data di Roma da sola è ambigua.
    const accettata = proposta(2, 'EROGATORE', 'ACCETTATA', { dataOra: '2027-10-31T01:30:45Z' });
    const pronto = moduloAccordo();
    const nuova = [proposta(3, 'BANCO'), { ...accettata, stato: 'SUPERATA' }];
    const scambio = sezione(t, [trattativa('BANCO', [accettata], ['PROPONI']), trattativa('BANCO', nuova, ['PROPONI'])],
        { accordo: pronto.form });
    await scambio.scambio.rileggi();
    assert.equal(pronto.invio.hasAttribute('aria-disabled'), false);
    assert.equal(pronto.nota.textContent, 'L’erogatore ha dato l’assenso: aggiungi il referente sul posto e conferma.');
    assert.equal(pronto.quando.hidden, true, 'data e luogo sono quelli accettati');
    assert.equal(pronto.dallaProposta.hidden, false, 'la conferma riprende la proposta accettata');
    assert.equal(pronto.dallaProposta.textContent, '31 ott 2027, 02:30 · Sede di via Roma 1');
    assert.equal(scambio.oppure.hidden, true, 'con l’assenso resta solo la conferma');
    assert.deepEqual([pronto.referente.hidden, pronto.referente.disabled], [false, false]);
    assert.deepEqual(datiAccordo(pronto.campi), {
        modalita: 'IN_PRESENZA', istante: '2027-10-31T01:30:45Z', dataOra: '2027-10-31T02:30', luogo: 'Sede di via Roma 1'
    });
    const corpo = preparaAccordo({ ...datiAccordo(pronto.campi), nomeReferente: 'Anna', cognomeReferente: 'Rossi',
        telefonoReferente: '081 0000000' });
    assert.equal(corpo.dataOra, '2027-10-31T01:30:45Z', 'parte l’istante accettato, con secondi e fuso');

    await scambio.scambio.rileggi();
    assert.equal(pronto.quando.hidden, false, 'una nuova proposta toglie i dati di quella accettata');
    assert.equal(pronto.dallaProposta.hidden, true);
    assert.equal(scambio.oppure.hidden, false);
    assert.deepEqual(datiAccordo(pronto.campi), { modalita: 'IN_PRESENZA', istante: '', dataOra: '', luogo: '' });

    const remoto = moduloAccordo();
    const distanza = sezione(t, [trattativa('BANCO',
        [proposta(2, 'EROGATORE', 'ACCETTATA', { modalita: 'A_DISTANZA', luogo: null })], ['PROPONI'],
        { modalita: 'A_DISTANZA' })], { accordo: remoto.form });
    await distanza.scambio.rileggi();
    assert.deepEqual([remoto.link.hidden, remoto.referente.hidden], [false, true]);
    assert.equal(remoto.campi.modalita.nodo.value, 'A_DISTANZA');
    assert.equal(remoto.campi.luogo.nodo.value, '');
});

test('#659 · la lettura delle fasce serve proposta e accordo manuale e segue anche la controproposta', async t => {
    const fasce = [{ giorno: 1, inizio: '09:00', fine: '11:00' }];
    for (const parte of ['BANCO', 'EROGATORE']) {
        const accordo = parte === 'BANCO' ? moduloAccordo() : null;
        const proposte = accordo ? [] : [proposta(1, 'BANCO')];
        const vista = trattativa(parte, proposte, ['PROPONI']);
        const ui = sezione(t, [vista, fasce, vista, new Error('offline')], { accordo: accordo?.form });
        ui.sezioneNodo.dataset.orariOpt = 'true';
        const documento = creaDocumento();
        const campi = [ui.campi, accordo?.campi].filter(Boolean);
        for (const gruppo of campi) gruppo.dataOra.nodo = creaCampoData(documento, { type: 'datetime-local' });
        await ui.scambio.rileggi();
        assert.equal(ui.chiamate[1].url, URL_PROPOSTE + '/orari');
        for (const gruppo of campi) {
            const etichetta = gruppo.dataOra.nodo.parentElement;
            gruppo.dataOra.nodo.value = '2030-03-04T13:30';
            assert.match(etichetta.querySelector('.data-orari').textContent, /fuori dalle fasce/);
        }
        await ui.scambio.rileggi();
        for (const gruppo of campi) {
            assert.equal(gruppo.dataOra.nodo.parentElement.querySelector('.data-orari').textContent, 'Orari non disponibili');
            assert.equal(gruppo.dataOra.nodo.value, '2030-03-04T13:30');
        }
        ui.sezioneNodo.dataset.orariOpt = 'false';
        ui.scambio.mostra(vista);
        assert.equal(ui.campi.dataOra.nodo.parentElement.querySelector('.data-orari').hidden, true);
    }
});
