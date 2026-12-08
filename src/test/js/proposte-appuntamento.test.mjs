/*
 * Proposte di appuntamento nella pagina della richiesta (#400): proposta corrente, azioni consentite alla parte,
 * modalità stabilita dall'assegnazione, controproposta che risponde alla proposta corrente, assenso che non è la
 * conferma, proposte sostituite, conflitti e errori sui campi. Il DOM è quello minimo condiviso dai test.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';
import {
    corpoProposta, etichettaProponi, propostaCorrente, riportaNellAccordo, ScambioProposte, statoPerLaParte
} from '../../main/resources/static/js/proposte-appuntamento.js';

const RICHIESTA = '7d3c2f1e-0000-4000-8000-000000000001';
const URL_PROPOSTE = `/api/richieste/${RICHIESTA}/proposte`;

function installaDocumento(t, nodi = {}) {
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    const documento = {
        activeElement: null,
        createElement: tag => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) }),
        getElementById: id => nodi[id] ?? null
    };
    Object.defineProperty(globalThis, 'document', { value: documento, configurable: true });
    t.after(() => (precedente ? Object.defineProperty(globalThis, 'document', precedente) : delete globalThis.document));
    return documento;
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
function sezione(t, risposte) {
    const { form, campi } = modulo(['dataOra', 'luogo', 'preferenze']);
    form.hidden = true;
    const nodi = {
        'proposta-corrente': new NodoFinto('div'), 'proposte-azioni': new NodoFinto('div'), 'form-proposta': form,
        'proposta-legenda': new NodoFinto('legend'), 'proposta-modalita': new NodoFinto('p'),
        'proposta-campo-luogo': new NodoFinto('label'), 'esito-proposte': new NodoFinto('p'),
        'proposte-precedenti': new NodoFinto('details'), 'proposta-chiudi': new NodoFinto('button'),
        'proposte-aggiorna': new NodoFinto('button')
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
    const scambio = new ScambioProposte(new NodoFinto('section'), RICHIESTA, { leggi, documento });
    const pulsanti = () => nodi['proposte-azioni'].children.map(nodo => nodo.textContent);
    const pulsante = testo => nodi['proposte-azioni'].children.find(nodo => nodo.textContent === testo);
    return { scambio, nodi, campi, chiamate, pulsanti, pulsante };
}

test('la proposta corrente è la più recente non sostituita; l’etichetta dice che cosa si propone', () => {
    assert.equal(propostaCorrente(trattativa('BANCO')), null);
    assert.equal(propostaCorrente(trattativa('BANCO', [proposta(1, 'BANCO', 'SUPERATA')])), null);
    assert.equal(propostaCorrente(trattativa('BANCO', [proposta(2, 'EROGATORE'), proposta(1, 'BANCO', 'SUPERATA')])).numero, 2);

    assert.equal(etichettaProponi(trattativa('BANCO')), 'Proponi un appuntamento');
    assert.equal(etichettaProponi(trattativa('BANCO', [proposta(1, 'BANCO')])), 'Modifica la proposta');
    assert.equal(etichettaProponi(trattativa('EROGATORE', [proposta(1, 'BANCO')])), 'Proponi un’alternativa');
    assert.equal(etichettaProponi(trattativa('EROGATORE', [proposta(1, 'BANCO', 'ACCETTATA')])), 'Proponi un’altra data');
});

test('l’assenso non è presentato come conferma: per l’erogatore la conferma resta del Banco', () => {
    assert.equal(statoPerLaParte(proposta(1, 'BANCO'), 'BANCO'), 'In attesa della risposta dell’erogatore.');
    assert.equal(statoPerLaParte(proposta(2, 'EROGATORE'), 'EROGATORE'), 'In attesa della risposta del Banco.');
    assert.match(statoPerLaParte(proposta(1, 'BANCO'), 'EROGATORE'), /^Attende la tua risposta/);
    assert.match(statoPerLaParte(proposta(1, 'BANCO', 'ACCETTATA'), 'EROGATORE'), /solo quando il Banco conferma l’accordo/);
    assert.match(statoPerLaParte(proposta(2, 'EROGATORE', 'ACCETTATA'), 'BANCO'), /Conferma l’accordo/);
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

test('il Banco senza proposte può solo proporre; l’erogatore vede la proposta, l’assenso e l’alternativa', async t => {
    const banco = sezione(t, [trattativa('BANCO', [], ['PROPONI'])]);
    await banco.scambio.rileggi();
    assert.deepEqual(banco.pulsanti(), ['Proponi un appuntamento']);
    assert.match(banco.nodi['proposta-corrente'].textContent, /Nessuna proposta inviata/);
    assert.equal(banco.nodi['proposte-precedenti'].hidden, true);

    const erogatore = sezione(t, [trattativa('EROGATORE',
        [proposta(2, 'BANCO', 'IN_ATTESA', { preferenze: 'Ingresso dal cortile' }), proposta(1, 'BANCO', 'SUPERATA')],
        ['PROPONI', 'ASSENTI'])]);
    await erogatore.scambio.rileggi();
    assert.deepEqual(erogatore.pulsanti(), ['Dai l’assenso', 'Proponi un’alternativa']);
    const corrente = erogatore.nodi['proposta-corrente'].textContent;
    assert.match(corrente, /Proposta del Banco · n\. 2/);
    assert.match(corrente, /Sede di via Roma 1/);
    assert.match(corrente, /Ingresso dal cortile/);
    assert.equal(erogatore.nodi['proposte-precedenti'].hidden, false);
    assert.equal(erogatore.nodi['proposte-precedenti'].querySelector('summary').textContent, 'Proposte precedenti (1)');
    assert.match(erogatore.nodi['proposte-precedenti'].querySelector('ol').textContent, /n\. 1 .* sostituita/);
    assert.deepEqual(erogatore.chiamate, [{ url: URL_PROPOSTE, metodo: 'GET', corpo: undefined }]);
});

test('l’assenso va alla proposta corrente e il messaggio ricorda che la conferma spetta al Banco', async t => {
    const prima = trattativa('EROGATORE', [proposta(1, 'BANCO')], ['PROPONI', 'ASSENTI']);
    const dopo = trattativa('EROGATORE', [proposta(1, 'BANCO', 'ACCETTATA')], ['PROPONI']);
    const { scambio, nodi, chiamate, pulsanti, pulsante } = sezione(t, [prima, dopo]);
    await scambio.rileggi();

    await pulsante('Dai l’assenso').dispatch('click');

    assert.deepEqual(chiamate.at(-1), { url: URL_PROPOSTE + '/1/assenso', metodo: 'POST', corpo: undefined });
    assert.match(nodi['esito-proposte'].textContent, /quando il Banco conferma l’accordo/);
    assert.doesNotMatch(nodi['esito-proposte'].textContent, /confermato/);
    assert.deepEqual(pulsanti(), ['Proponi un’altra data'], 'niente secondo assenso');
    assert.match(nodi['proposta-corrente'].textContent, /Assenso registrato/);
});

test('la controproposta parte dai valori correnti, segue la modalità dell’assegnazione e chiude il modulo', async t => {
    const prima = trattativa('EROGATORE', [proposta(1, 'BANCO')], ['PROPONI', 'ASSENTI']);
    const dopo = trattativa('EROGATORE', [proposta(2, 'EROGATORE'), proposta(1, 'BANCO', 'SUPERATA')], ['PROPONI']);
    const { scambio, nodi, campi, chiamate, pulsante } = sezione(t, [prima, dopo]);
    await scambio.rileggi();

    pulsante('Proponi un’alternativa').dispatchEvent({ type: 'click' });
    assert.equal(nodi['form-proposta'].hidden, false);
    assert.equal(nodi['proposta-legenda'].textContent, 'Proponi un’alternativa');
    assert.match(nodi['proposta-modalita'].textContent, /in presenza, come prevede l’assegnazione/);
    assert.equal(campi.dataOra.nodo.value, '2030-03-14T10:30', 'data e ora in ora di Roma');
    assert.equal(campi.luogo.nodo.value, 'Sede di via Roma 1');
    assert.equal(nodi['proposta-campo-luogo'].hidden, false);

    campi.dataOra.nodo.value = '2030-03-15T11:00';
    await nodi['form-proposta'].dispatch('submit');

    assert.deepEqual(chiamate.at(-1), { url: URL_PROPOSTE, metodo: 'POST',
        corpo: { revisione: 1, modalita: 'IN_PRESENZA', dataOra: '2030-03-15T11:00', luogo: 'Sede di via Roma 1' } });
    assert.equal(nodi['form-proposta'].hidden, true);
    assert.equal(nodi['esito-proposte'].textContent, 'Proposta inviata al Banco.');
    assert.match(nodi['proposta-corrente'].textContent, /La tua proposta · n\. 2/);
});

test('a distanza il luogo non si chiede e non si invia', async t => {
    const remota = trattativa('BANCO', [], ['PROPONI'], { modalita: 'A_DISTANZA' });
    const { scambio, nodi, campi, chiamate, pulsante } = sezione(t, [remota, remota]);
    await scambio.rileggi();

    pulsante('Proponi un appuntamento').dispatchEvent({ type: 'click' });
    assert.equal(nodi['proposta-campo-luogo'].hidden, true);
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
    assert.match(nodi['esito-proposte'].textContent, /la proposta è cambiata/);
    assert.ok(nodi['esito-proposte'].classList.contains('picus-errore'));
    assert.match(nodi['proposta-corrente'].textContent, /n\. 2/);
    assert.equal(pulsante('Dai l’assenso').disabled, false, 'si può rispondere alla proposta aggiornata');
});

test('gli errori sui campi restano accanto ai campi e il modulo resta aperto', async t => {
    const vista = trattativa('BANCO', [], ['PROPONI']);
    const errore = new ErroreHttp(400, { codice: 'BAD_REQUEST', messaggio: 'Controlla i campi della richiesta',
        campi: { dataOra: 'Indica una data e un orario non ancora passati' } });
    const { scambio, nodi, campi, pulsante } = sezione(t, [vista, errore]);
    await scambio.rileggi();
    pulsante('Proponi un appuntamento').dispatchEvent({ type: 'click' });
    campi.dataOra.nodo.value = '2020-01-01T10:00';

    await nodi['form-proposta'].dispatch('submit');

    assert.equal(nodi['form-proposta'].hidden, false);
    assert.equal(campi.dataOra.nodo.getAttribute('aria-invalid'), 'true');
    assert.match(campi.dataOra.etichetta.textContent, /non ancora passati/);
    assert.equal(nodi['esito-proposte'].textContent, 'Controlla i campi della richiesta');
    assert.equal(nodi['form-proposta'].querySelector('fieldset').disabled, false);
});

test('con la richiesta non più in programmazione lo scambio è chiuso e non offre azioni', async t => {
    const chiusa = trattativa('BANCO', [proposta(1, 'BANCO', 'ACCETTATA')], [], { aperta: false, modalita: null });
    const { scambio, nodi, pulsanti } = sezione(t, [chiusa]);
    await scambio.rileggi();
    assert.deepEqual(pulsanti(), []);
    assert.equal(nodi['proposte-azioni'].hidden, true);
    assert.match(nodi['proposta-corrente'].textContent, /le proposte sono chiuse/);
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

test('il Banco riporta nell’accordo la proposta accettata: data in ora di Roma, modalità e luogo', t => {
    installaDocumento(t);
    const { form, campi } = modulo(['modalita', 'dataOra', 'luogo', 'nomeReferente', 'link']);
    const eventi = [];
    for (const { nodo } of Object.values(campi)) nodo.addEventListener('change', () => eventi.push(nodo.name));

    assert.equal(riportaNellAccordo(proposta(2, 'EROGATORE', 'ACCETTATA'), form), true);

    assert.equal(campi.modalita.nodo.value, 'IN_PRESENZA');
    assert.equal(campi.dataOra.nodo.value, '2030-03-14T10:30');
    assert.equal(campi.luogo.nodo.value, 'Sede di via Roma 1');
    assert.deepEqual(eventi, ['modalita', 'dataOra', 'luogo'], 'anteprima e campi del modulo si aggiornano');
    assert.equal(globalThis.document.activeElement, campi.nomeReferente.nodo, 'resta da indicare il referente');
    assert.equal(riportaNellAccordo(proposta(2, 'EROGATORE', 'ACCETTATA'), null), false);
});

test('il pulsante «Riporta nell’accordo» compare solo al Banco con una proposta accettata', async t => {
    const accettata = trattativa('BANCO', [proposta(2, 'EROGATORE', 'ACCETTATA')], ['PROPONI']);
    const conAccordo = sezione(t, [accettata]);
    conAccordo.scambio.nodi.accordo = modulo(['dataOra']).form;
    await conAccordo.scambio.rileggi();
    assert.deepEqual(conAccordo.pulsanti(), ['Proponi un’altra data', 'Riporta nell’accordo']);

    const inAttesa = sezione(t, [trattativa('BANCO', [proposta(1, 'BANCO')], ['PROPONI'])]);
    inAttesa.scambio.nodi.accordo = modulo(['dataOra']).form;
    await inAttesa.scambio.rileggi();
    assert.deepEqual(inAttesa.pulsanti(), ['Modifica la proposta']);
});
