/*
 * Conferma di lettura di chi ha ricevuto la comunicazione, nella sua pagina (/comunicazioni/{id}): «Confermo la
 * lettura», o l'apertura stessa se il Banco ha scelto la conferma all'apertura, chiama il server una volta e, solo se
 * riesce, mostra la data e avvisa i contatori della pagina.
 * Solo dati sintetici; fetch è simulato.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { sostituisciGlobali } from './supporto/ambiente.mjs';
import { avviaComunicazione } from '../../main/resources/static/js/dettaglio-comunicazione.js';

/** Risposta del server: il riscontro salvato, con l'istante e il modo della prima conferma. */
const riscontro = (confermataIl, confermataAllApertura = false) => Response.json({ confermataIl, confermataAllApertura });

const CONFERMA_COL_PULSANTE = '/api/comunicazioni/messaggio/ricezione?origine=PULSANTE';
const CONFERMA_ALL_APERTURA = '/api/comunicazioni/messaggio/ricezione?origine=APERTURA';

function nodo(tag, aggancio, ...figli) {
    const elemento = new NodoFinto(tag);
    if (aggancio) elemento.setAttribute(aggancio, '');
    elemento.append(...figli);
    return elemento;
}

/**
 * Pagina di chi l'ha ricevuta, come nel template: la richiesta di conferma o, se già data, la sua data. Con
 * {@code allApertura} la richiesta è quella della conferma all'apertura, con «Riprova» nascosto.
 */
function prepara(t, rispondi, { giaConfermata = false, allApertura = false } = {}) {
    const pulsanteConferma = nodo('button', 'data-conferma-lettura');
    pulsanteConferma.hidden = allApertura;
    const richiesta = nodo('div', allApertura ? 'data-in-conferma' : 'data-da-confermare', pulsanteConferma);
    const frase = nodo('span', 'data-confermata-frase');
    frase.textContent = allApertura ? 'Lettura confermata il' : 'Hai confermato la lettura il';
    const quando = nodo('time', 'data-confermata-il');
    const fatta = nodo('p', 'data-confermata', frase, quando);
    fatta.hidden = !giaConfermata;
    const esito = nodo('p', 'data-conferma-esito');
    const tappaQuando = nodo('span', 'data-tappa-quando');
    tappaQuando.textContent = 'Non ancora';
    const tappa = nodo('li', 'data-tappa-conferma', tappaQuando);
    const sezione = nodo('section', 'data-conferma', ...(giaConfermata ? [] : [richiesta]), fatta, esito, tappa);
    sezione.dataset.allApertura = String(allApertura);
    const pagina = nodo('main', null, sezione);
    pagina.id = 'contenuto';
    pagina.dataset.comunicazioneId = 'messaggio';
    const documento = Object.assign(new EventTarget(), {
        activeElement: null,
        createElement: tag => new NodoFinto(tag),
        getElementById: id => (id === 'contenuto' ? pagina : null)
    });
    const chiamate = [];
    sostituisciGlobali(t, {
        document: documento,
        fetch: async (url, opzioni = {}) => {
            chiamate.push({ url, metodo: opzioni.method ?? 'GET', headers: opzioni.headers ?? {} });
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'prova' });
            return rispondi(url, opzioni);
        }
    });
    let avvisi = 0;
    documento.addEventListener('comunicazioni:ricezione-confermata', () => avvisi++);
    return {
        chiamate, documento, richiesta, fatta, frase, quando, esito, tappa, tappaQuando,
        pulsante: pulsanteConferma,
        avvisi: () => avvisi
    };
}

test('la conferma di lettura avvisa i contatori solo quando il server la registra', async t => {
    let tentativi = 0;
    const pagina = prepara(t, (url, opzioni) => {
        assert.equal(url, CONFERMA_COL_PULSANTE, 'la richiesta dice che arriva dal pulsante');
        assert.equal(opzioni.method, 'POST');
        assert.equal(opzioni.headers['X-CSRF-TOKEN'], 'prova');
        tentativi++;
        return tentativi === 1 ? new Response(null, { status: 503 }) : riscontro('2026-03-01T09:00:00Z');
    });
    avviaComunicazione();

    await pagina.pulsante.dispatch('click');
    assert.equal(pagina.pulsante.disabled, false, 'dopo un errore si può riprovare');
    assert.ok(pagina.esito.classList.contains('picus-errore'));
    assert.equal(pagina.richiesta.hidden, false);
    assert.equal(pagina.fatta.hidden, true);
    assert.equal(pagina.avvisi(), 0);

    await pagina.pulsante.dispatch('click');
    assert.equal(pagina.richiesta.hidden, true);
    assert.equal(pagina.fatta.hidden, false);
    assert.equal(pagina.quando.dateTime, '2026-03-01T09:00:00Z');
    assert.match(pagina.quando.textContent, /^1 mar 2026, \d{2}:00$/);
    assert.equal(pagina.esito.textContent, '');
    assert.equal(pagina.esito.classList.contains('picus-errore'), false);
    assert.equal(pagina.documento.activeElement, pagina.fatta, 'il fuoco passa alla conferma registrata');
    assert.equal(pagina.avvisi(), 1);
});

test('una comunicazione già confermata non offre il pulsante e non chiede nulla al server', t => {
    const pagina = prepara(t, () => assert.fail('nessuna richiesta attesa'), { giaConfermata: true });
    avviaComunicazione();
    assert.equal(pagina.fatta.hidden, false);
    assert.deepEqual(pagina.chiamate, []);
});

test('con la conferma esplicita la sola apertura non chiede nulla al server: resta il pulsante', t => {
    const pagina = prepara(t, () => assert.fail('nessuna richiesta attesa'));
    avviaComunicazione();
    assert.deepEqual(pagina.chiamate, []);
    assert.equal(pagina.richiesta.hidden, false);
    assert.equal(pagina.fatta.hidden, true);
    assert.equal(pagina.avvisi(), 0);
});

test('con il pulsante la data si legge «Hai confermato la lettura il» e la tappa della conferma si compie', async t => {
    const pagina = prepara(t, () => riscontro('2026-07-12T05:00:00Z'));
    avviaComunicazione();

    await pagina.pulsante.dispatch('click');
    assert.equal(pagina.frase.textContent, 'Hai confermato la lettura il ');
    assert.equal(pagina.quando.textContent, '12 lug 2026, 07:00');
    assert.equal(pagina.tappaQuando.textContent, pagina.quando.textContent);
    assert.equal(pagina.tappa.dataset.fatta, '');
});

test('con la conferma all’apertura la pagina conferma da sola, una volta, senza spostare il fuoco', async t => {
    const pagina = prepara(t, () => riscontro('2026-07-12T05:00:00Z', true), { allApertura: true });

    await avviaComunicazione();

    assert.deepEqual(pagina.chiamate.filter(({ metodo }) => metodo === 'POST').map(({ url }) => url),
        [CONFERMA_ALL_APERTURA], 'la richiesta dice che arriva dall’apertura');
    assert.equal(pagina.richiesta.hidden, true);
    assert.equal(pagina.fatta.hidden, false);
    assert.equal(pagina.frase.textContent, 'Lettura confermata il ');
    assert.equal(pagina.quando.textContent, '12 luglio 2026, 07:00', 'la frase dice il mese per esteso');
    assert.equal(pagina.tappaQuando.textContent, '12 lug 2026, 07:00', 'le tappe restano nel formato breve');
    assert.equal(pagina.documento.activeElement, null, 'all’apertura il fuoco resta all’inizio della pagina');
    assert.equal(pagina.avvisi(), 1, 'il contatore del menu si aggiorna');
});

test('l’8 e l’11 l’articolo della frase si elide davanti alla data', async t => {
    const pagina = prepara(t, () => riscontro('2026-12-08T05:00:00Z', true), { allApertura: true });

    await avviaComunicazione();

    assert.equal(pagina.frase.textContent + pagina.quando.textContent, 'Lettura confermata l’8 dicembre 2026, 06:00');
});

test('se la conferma all’apertura non riesce compare «Riprova», che la ripete', async t => {
    let tentativi = 0;
    const pagina = prepara(t, () => {
        tentativi++;
        return tentativi === 1 ? new Response(null, { status: 503 }) : riscontro('2026-07-12T05:00:00Z', true);
    }, { allApertura: true });

    await avviaComunicazione();
    assert.equal(pagina.pulsante.hidden, false, '«Riprova» compare solo dopo l’errore');
    assert.equal(pagina.pulsante.disabled, false);
    assert.ok(pagina.esito.classList.contains('picus-errore'));
    assert.equal(pagina.fatta.hidden, true);
    assert.equal(pagina.avvisi(), 0);

    await pagina.pulsante.dispatch('click');
    assert.equal(pagina.fatta.hidden, false);
    assert.equal(pagina.frase.textContent, 'Lettura confermata il ');
    assert.equal(pagina.avvisi(), 1);
    assert.deepEqual(pagina.chiamate.filter(({ metodo }) => metodo === 'POST').map(({ url }) => url),
        [CONFERMA_ALL_APERTURA, CONFERMA_ALL_APERTURA], '«Riprova» ripete la conferma all’apertura');
});

test('se intanto il Banco ha scelto il pulsante la conferma all’apertura non vale: la pagina si ricarica', async t => {
    const pagina = prepara(t, () => Response.json({
        codice: 'CONFERMA_CON_PULSANTE',
        messaggio: 'Il Banco ora chiede di confermare la lettura con il pulsante: aggiorna la pagina.',
        campi: {}
    }, { status: 409 }), { allApertura: true });
    let ricariche = 0;

    await avviaComunicazione(undefined, { ricarica: () => ricariche++ });

    assert.equal(ricariche, 1, 'la pagina nuova mostra «Confermo la lettura»');
    assert.equal(pagina.fatta.hidden, true, 'nessuna conferma mostrata');
    assert.equal(pagina.richiesta.hidden, false);
    assert.equal(pagina.pulsante.hidden, true, 'niente «Riprova»: ripeterebbe una conferma che non vale più');
    assert.equal(pagina.esito.textContent,
        'Il Banco ora chiede di confermare la lettura con il pulsante: aggiorna la pagina.');
    assert.equal(pagina.avvisi(), 0, 'il contatore del menu non cambia');
});

test('la frase segue il riscontro salvato, anche se la conferma era già arrivata in un altro modo', async t => {
    // Il pulsante premuto qui arriva dopo una conferma all'apertura data in un'altra scheda: vale quella.
    const pagina = prepara(t, () => riscontro('2026-07-12T05:00:00Z', true));
    avviaComunicazione();

    await pagina.pulsante.dispatch('click');
    assert.equal(pagina.frase.textContent, 'Lettura confermata il ');
    assert.equal(pagina.quando.textContent, '12 luglio 2026, 07:00');

    const apertura = prepara(t, () => riscontro('2026-07-12T05:00:00Z', false), { allApertura: true });
    await avviaComunicazione();
    assert.equal(apertura.frase.textContent, 'Hai confermato la lettura il ');
    assert.equal(apertura.quando.textContent, '12 lug 2026, 07:00');
});
