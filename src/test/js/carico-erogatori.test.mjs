import test from 'node:test';
import assert from 'node:assert/strict';
import { guidaCarico, mostraCarico, quadroCarichi, seguiCarichi } from '../../main/resources/static/js/carico-erogatori.js';
import { ACCORPAMENTO, avviaAggiornamenti, creaAggiornamenti } from '../../main/resources/static/js/aggiornamenti.js';
import { avviaCoordinamento } from '../../main/resources/static/js/coordinamento-richiesta.js';
import { creaPannelloSede } from '../../main/resources/static/js/mappa-pannello.js';
import { mantieniComandoVisibile } from '../../main/resources/static/js/dom.js';
import { listRow, renderList, riordinaLista } from '../../main/resources/static/js/list-view.js';
import { NodoFinto, OpzioneFinta } from './supporto/dom-finto.mjs';
import { FlussoFinto } from './supporto/flusso-finto.mjs';
import { prossimoGiro, rispostaInSospeso, sostituisciGlobali } from './supporto/ambiente.mjs';

function candidato(nome, caricoAppuntamenti, praticheDaFissare, caricoMinore = false, ricalcoloTraMs = null) {
    return { erogatore: { accountId: nome, nomeVisualizzato: nome, ambito: 'STESSO_COMUNE',
        tipo: 'INTERNO_BANCO', comuneCodice: 'napoli' },
        caricoAppuntamenti, praticheDaFissare, caricoMinore, ricalcoloTraMs };
}

function pagina(t) {
    const documento = Object.assign(new NodoFinto('#document'), {
        createElement: tag => new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag),
        visibilityState: 'visible', activeElement: null, defaultView: new EventTarget()
    });
    sostituisciGlobali(t, { document: documento, Option: OpzioneFinta });
    return new NodoFinto('main');
}

test('Q-10: zero reale, singolare, plurale, minimi ex aequo e nessuno zero implicito', t => {
    pagina(t);
    const nodo = new NodoFinto('p');
    const gruppo = [candidato('A', 1, 2, true), candidato('B', 1, 0, true), candidato('C', 3, 0)];
    const quadro = quadroCarichi(gruppo);
    for (const c of gruppo.slice(0, 2)) {
        mostraCarico(nodo, c, quadro);
        assert.match(nodo.textContent, /1 confermato · [02] da fissare/);
        assert.equal(nodo.querySelector('.carico-minore').textContent, 'Carico minore');
    }
    mostraCarico(nodo, gruppo[2], quadro);
    assert.equal(nodo.textContent, '3 confermati · 0 da fissare');
    for (const valore of [undefined, null, -1, 0.3, '0']) {
        const mancante = candidato('A', valore, 1, true);
        mostraCarico(nodo, mancante, quadroCarichi([mancante]));
        assert.equal(nodo.textContent, 'Carico non aggiornato');
    }
    const zero = candidato('A', 0, 0);
    mostraCarico(nodo, zero, quadroCarichi([zero]));
    assert.equal(nodo.textContent, '0 confermati · 0 da fissare');
});

test('Il timer supera la mezzanotte, conserva il confermato all’inizio e poi rilegge senza altri eventi', async t => {
    const principale = pagina(t);
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const intervallo = 11 * 60 * 60 * 1000; // dalle 23 alle 10 del giorno dopo
    let letture = 0;
    const primo = candidato('A', 1, 0, false, intervallo + 1);
    let quadro = quadroCarichi([primo]);
    const riga = new NodoFinto('p');
    const pannello = creaPannelloSede(principale, {
        descriviVoce: () => ({ meta: 'Operatore' }), azioniVoce: () => [],
        carichi: () => quadro, riprova: () => {}
    });
    const apriSede = titolo => pannello.apri({ tipo: 'banco', titolo, voci: [{ candidato: primo }] });
    const verifica = testo => {
        assert.equal(riga.textContent, testo);
        assert.equal(pannello.elemento.querySelector('.erogatore-carico').textContent, testo);
    };
    mostraCarico(riga, primo, quadro);
    apriSede('Napoli');
    const seguiti = seguiCarichi(principale, async () => {
        letture++;
        return [candidato('A', 0, 0)];
    }, { segui: () => {}, ora: () => 0 });
    await seguiti.avvia([primo], nuovi => {
        quadro = quadroCarichi(nuovi);
        mostraCarico(riga, primo, quadro);
        pannello.aggiornaCarichi();
    });
    const finoAMezzanotte = 60 * 60 * 1000;
    t.mock.timers.tick(finoAMezzanotte);
    verifica('1 confermato · 0 da fissare');
    t.mock.timers.tick(intervallo - finoAMezzanotte);
    assert.equal(letture, 0);
    verifica('1 confermato · 0 da fissare');
    t.mock.timers.tick(1);
    await prossimoGiro();
    assert.equal(letture, 1);
    verifica('0 confermati · 0 da fissare');
    apriSede('Portici');
    verifica('0 confermati · 0 da fissare');
    t.mock.timers.tick(intervallo);
    assert.equal(letture, 1);
});

test('Due segnali di un’altra pratica provocano una sola lettura, anche al rientro e al pronto del flusso', async t => {
    const principale = pagina(t);
    t.mock.timers.enable({ apis: ['setTimeout', 'setInterval'] });
    const flusso = new FlussoFinto();
    const eventi = creaAggiornamenti({ documento: document, apri: () => flusso });
    const dati = [candidato('A', 0, 1), candidato('B', 0, 0)];
    const leggi = t.mock.fn(async () => [dati[1], candidato('A', 1, 0)]);
    const pubblica = t.mock.fn();
    const seguiti = seguiCarichi(principale, leggi, { segui: eventi.iscrivi });
    await seguiti.avvia(dati, pubblica);
    eventi.avvia();
    const avanza = async () => { t.mock.timers.tick(ACCORPAMENTO); await prossimoGiro(); };
    flusso.invia('pronto');
    await avanza();
    assert.equal(leggi.mock.callCount(), 1);
    flusso.invia('richieste', { id: 'altra' });
    flusso.invia('richieste', { id: 'ancora-una' });
    await avanza();
    assert.equal(leggi.mock.callCount(), 2);
    assert.equal(pubblica.mock.calls.at(-1).arguments[0][1].caricoAppuntamenti, 1);
    document.visibilityState = 'hidden';
    await document.dispatch('visibilitychange');
    document.visibilityState = 'visible';
    await document.dispatch('visibilitychange');
    await avanza();
    assert.equal(leggi.mock.callCount(), 3);
});

test('Una risposta tardiva non sovrascrive i dati nuovi. Un errore sospende il minimo fino a Riprova', async t => {
    const principale = pagina(t);
    const lenta = rispostaInSospeso();
    const iniziali = [candidato('A', 0, 1)];
    const nuovi = [candidato('A', 1, 0)];
    const risposte = [lenta.risposta, nuovi, null, iniziali];
    const seguiti = seguiCarichi(principale, async () => {
        const dati = risposte.shift();
        if (!dati) throw new Error('rete');
        return dati;
    }, { segui: () => {} });
    const guida = guidaCarico(seguiti.riprova);
    const avviso = guida.box.querySelector('.avviso-carico');
    const aggiornamenti = [];
    await seguiti.avvia(iniziali, dati => {
        aggiornamenti.push(dati);
        guida.aggiorna({ aggiornato: Boolean(dati) });
    });
    const vecchia = seguiti.riprova();
    await seguiti.riprova();
    lenta.consegna(iniziali);
    await vecchia;
    assert.deepEqual(aggiornamenti, [nuovi]);
    await seguiti.riprova();
    assert.equal(aggiornamenti.at(-1), null);
    assert.equal(avviso.hidden, false);
    const pulsante = avviso.querySelector('button');
    pulsante.focus();
    await pulsante.dispatch('click');
    assert.equal(avviso.hidden, true);
    assert.equal(aggiornamenti.at(-1), iniziali);
    assert.ok(document.activeElement === guida.box);
    assert.equal(guida.box.getAttribute('role'), 'group');
    assert.equal(guida.box.getAttribute('aria-label'), 'Carichi aggiornati.');
    const conferma = guida.box.children[1];
    assert.equal(conferma.hidden, false);
    assert.equal(conferma.textContent, 'Carichi aggiornati.');
    await guida.box.dispatch('blur');
    assert.equal(conferma.hidden, true);
    assert.equal(guida.box.getAttribute('aria-label'), null);
    assert.equal(guida.box.querySelector('details'), null, 'nessuna tendina «Come si confrontano i carichi?»');
});

test('#665 · Riprova riallinea lista e mappa e lascia il focus nel pannello aperto', async t => {
    const principale = pagina(t);
    const iniziale = candidato('A', 1, 0);
    const lista = new NodoFinto('p');
    let quadro = quadroCarichi([iniziale]);
    const leggi = t.mock.fn(async () => [candidato('A', 0, 0)]);
    leggi.mock.mockImplementationOnce(async () => { throw new Error('Rete non disponibile'); });
    const seguiti = seguiCarichi(principale, leggi, { segui: () => {} });
    const pannello = creaPannelloSede(principale, {
        descriviVoce: () => ({ meta: 'Napoli' }), azioniVoce: () => [],
        carichi: () => quadro, riprova: seguiti.riprova
    });
    pannello.apri({ tipo: 'banco', titolo: 'Banco', voci: [{ candidato: iniziale }] });
    const mappa = pannello.elemento.querySelector('.erogatore-carico');
    const avviso = pannello.elemento.querySelector('.avviso-carico');
    await seguiti.avvia([iniziale], dati => {
        quadro = dati ? quadroCarichi(dati) : { ...quadro, aggiornato: false };
        mostraCarico(lista, iniziale, quadro);
        pannello.aggiornaCarichi();
    });
    await seguiti.riprova();
    assert.deepEqual([lista.textContent, mappa.textContent], ['Carico non aggiornato', 'Carico non aggiornato'],
        'l’errore non diventa uno zero');
    assert.equal(avviso.hidden, false, 'comando di ripristino disponibile');
    const riprova = avviso.querySelector('button');
    riprova.focus();

    await riprova.dispatch('click');

    assert.equal(leggi.mock.callCount(), 2, 'una sola rilettura dopo il guasto');
    assert.deepEqual([lista.textContent, mappa.textContent], ['0 confermati · 0 da fissare', '0 confermati · 0 da fissare'],
        'il dato confermato è lo stesso nelle due viste');
    assert.equal(avviso.hidden, true, 'avviso ritirato');
    assert.ok(pannello.elemento.contains(document.activeElement), 'il focus resta nel pannello della sede');
    assert.equal(avviso.contains(document.activeElement), false, 'il focus lascia i comandi nascosti dopo il ritento');
});

test('Il riordino segue il comando solo se prima era visibile e ora esce dal riquadro o dalla finestra', t => {
    const riquadro = pagina(t);
    document.documentElement = { clientHeight: 600 };
    Object.assign(riquadro, { clientTop: 0, clientHeight: 500, getBoundingClientRect: () => ({ top: 150 }) });
    const riga = new NodoFinto('article');
    const comando = new NodoFinto('button');
    riga.append(comando);
    riquadro.append(riga);
    comando.focus();
    let quota = 250;
    comando.getBoundingClientRect = () => ({ top: quota, bottom: quota + 40 });
    riga.getBoundingClientRect = () => ({ height: 120 });
    riga.scrollIntoView = t.mock.fn();
    comando.scrollIntoView = t.mock.fn();
    const sposta = y => mantieniComandoVisibile(riquadro, [riga], () => { quota = y; });
    sposta(320);
    assert.equal(riga.scrollIntoView.mock.callCount(), 0);
    sposta(580);
    assert.equal(riga.scrollIntoView.mock.callCount(), 1);
    assert.equal(riga.scrollIntoView.mock.calls[0].arguments[0].block, 'nearest');
    sposta(850);
    assert.equal(riga.scrollIntoView.mock.callCount(), 1);
    quota = 280;
    riga.getBoundingClientRect = () => ({ height: 700 });
    sposta(120);
    assert.equal(comando.scrollIntoView.mock.callCount(), 1);
    assert.equal(riga.scrollIntoView.mock.callCount(), 1);
});

test('Sede condivisa e lista riordinano le righe conservando filtro, focus, scorrimento e destinatario', async t => {
    const principale = pagina(t);
    const opzioni = Array.from({ length: 7 }, (_, i) => candidato('Banco ' + i, 0, 1));
    let quadro = quadroCarichi(opzioni);
    const lista = new NodoFinto('div');
    const righe = opzioni.map(c => {
        const riga = new NodoFinto('article');
        riga.append(new NodoFinto('button'));
        return listRow(riga, { data: c, text: c.erogatore.nomeVisualizzato });
    });
    renderList(lista, righe);
    const cerca = lista.querySelector('input');
    cerca.value = 'Banco';
    await cerca.dispatch('input');
    lista.scrollTop = 90;
    const azione = righe[0].querySelector('button');
    azione.focus();
    const invertiti = opzioni.toReversed();
    quadro = quadroCarichi(invertiti);
    riordinaLista(lista, (a, b) => quadro.posizione(a.listData) - quadro.posizione(b.listData));
    assert.ok(document.activeElement === azione);
    assert.equal(lista.scrollTop, 90);
    assert.equal(cerca.value, 'Banco');
    assert.ok(righe[0].parentElement.lastElementChild === righe[0]);
    const scelte = [];
    const pannello = creaPannelloSede(principale, {
        descriviVoce: () => ({ meta: 'Napoli', esito: 'DISPONIBILE', testoEsito: 'Disponibile' }),
        carichi: () => quadro, riprova: () => {},
        azioniVoce: ({ candidato: c }) => {
            const pulsante = new NodoFinto('button');
            pulsante.addEventListener('click', () => scelte.push(c.erogatore.accountId));
            return [pulsante];
        }
    });
    pannello.apri({ tipo: 'banco', titolo: 'Banco', voci: opzioni.slice(0, 2).map(c => ({ candidato: c })) });
    const nomi = () => pannello.elemento.querySelectorAll('strong').map(n => n.textContent);
    assert.deepEqual(nomi(), ['Banco 1', 'Banco 0']);
    const comando = pannello.elemento.querySelector('.mappa-pannello-azioni').querySelector('button');
    comando.focus();
    quadro = quadroCarichi([candidato('Banco 0', 0, 1, true), candidato('Banco 1', 2, 0)]);
    pannello.aggiornaCarichi();
    assert.deepEqual(nomi(), ['Banco 0', 'Banco 1']);
    assert.ok(document.activeElement === comando);
    assert.equal(pannello.elemento.querySelectorAll('.carico-minore').length, 1);
    assert.match(pannello.elemento.textContent, /2 confermati · 0 da fissare/);
    quadro.aggiornato = false;
    pannello.aggiornaCarichi();
    assert.equal(pannello.elemento.querySelectorAll('.carico-minore').length, 0);
    assert.equal(pannello.elemento.querySelector('.avviso-carico').hidden, false);
    assert.deepEqual(scelte, []);
    await comando.dispatch('click');
    assert.deepEqual(scelte, ['Banco 1']);
    pannello.chiudi();
    assert.equal(pannello.elemento.hidden, true);
});

test('Nel dettaglio una pratica diversa aggiorna solo i candidati, anche dopo un errore di rete', async t => {
    const principale = pagina(t);
    principale.dataset = { richiestaId: 'aperta', azioni: 'INTERPELLA', banco: 'true' };
    const lista = new NodoFinto('div');
    const guida = new NodoFinto('div');
    const nodi = { 'coordinamento-azioni': new NodoFinto('div'), 'coordinamento-esito': new NodoFinto('p'),
        'guida-carico': guida, candidati: lista };
    document.getElementById = id => nodi[id] ?? null;
    t.mock.timers.enable({ apis: ['setTimeout', 'setInterval'] });
    let flusso;
    const chiamate = [];
    let dati = [candidato('Alfa', 0, 1), candidato('Beta', 0, 0)];
    sostituisciGlobali(t, {
        EventSource: class extends FlussoFinto {
            constructor(url) {
                super(url);
                flusso = this;
            }
        },
        location: { pathname: '/richieste/aperta', search: '' },
        fetch: async (url, opzioni) => {
            chiamate.push([url, opzioni.method]);
            if (url.endsWith('/candidati')) return dati ? Response.json(dati) : new Response(null, { status: 503 });
            return Response.json(url.endsWith('/azioni') ? { azioni: [] } : []);
        }
    });
    avviaAggiornamenti();
    await avviaCoordinamento(principale);
    const ordina = () => lista.querySelectorAll('.erogatore').map(r => r.listData.erogatore.accountId);
    assert.deepEqual(ordina(), ['Alfa', 'Beta']);
    const pulsante = lista.querySelector('.erogatore').querySelector('button');
    pulsante.focus();
    chiamate.length = 0;
    const avanza = async () => { t.mock.timers.tick(ACCORPAMENTO); await prossimoGiro(); };
    dati = [candidato('Beta', 0, 0, true, 60000), candidato('Alfa', 1, 0, false, 60000)];
    flusso.invia('pronto');
    await avanza();
    assert.deepEqual(ordina(), ['Beta', 'Alfa']);
    assert.ok(document.activeElement === pulsante);
    assert.equal(lista.querySelectorAll('.carico-minore').length, 1);
    dati = null;
    flusso.invia('richieste', { id: 'altra' });
    await avanza();
    assert.equal(lista.querySelectorAll('.carico-minore').length, 0);
    assert.doesNotMatch(lista.textContent, /0 confermati/);
    assert.equal(guida.querySelector('.avviso-carico').hidden, false);
    dati = [candidato('Alfa', 0, 0), candidato('Beta', 0, 0)];
    await guida.querySelector('button').dispatch('click');
    await prossimoGiro();
    assert.deepEqual(ordina(), ['Alfa', 'Beta']);
    assert.match(lista.textContent, /0 confermati · 0 da fissare/);
    assert.ok(lista.querySelector('.erogatore').querySelector('button') === pulsante);
    assert.deepEqual(chiamate, Array(3).fill(['/api/richieste/aperta/candidati', 'GET']));
});
