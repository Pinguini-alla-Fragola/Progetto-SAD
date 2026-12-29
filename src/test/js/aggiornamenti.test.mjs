import test from 'node:test';
import assert from 'node:assert/strict';

import {
    ACCORPAMENTO, ATTESA_MINIMA, CHIUSURA_NASCOSTA, GUARDIA, PERCORSO_EVENTI, PRIMA_LETTURA_ENTRO, RIPIEGO_DOPO,
    RIPIEGO_OGNI, creaAggiornamenti
} from '../../main/resources/static/js/aggiornamenti.js';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { sostituisciGlobale } from './supporto/ambiente.mjs';
import { FlussoFinto } from './supporto/flusso-finto.mjs';

/** Nodo con un attributo segnaposto, come quelli che il modulo cerca nella pagina. */
function conAttributo(attributo) {
    const nodo = new NodoFinto('div');
    nodo.setAttribute(attributo, '');
    return nodo;
}

/**
 * Pagina con l'avviso «Non aggiornato» e il suo «Ricarica», l'annuncio per i lettori di schermo e il contenuto; il
 * documento è anche quello globale, così il fuoco dato ai nodi si legge in activeElement.
 */
function pagina(t, { visibile = true } = {}) {
    const ricarica = conAttributo('data-aggiornamenti-ricarica');
    const avviso = conAttributo('data-aggiornamenti-fermi');
    avviso.hidden = true;
    avviso.append(ricarica);
    const annuncio = conAttributo('data-aggiornamenti-annuncio');
    const contenuto = new NodoFinto('main', { id: 'contenuto' });
    t.mock.method(contenuto, 'focus');
    const documento = new NodoFinto('#document');
    documento.append(avviso, annuncio, contenuto);
    Object.assign(documento, {
        activeElement: null,
        visibilityState: visibile ? 'visible' : 'hidden',
        defaultView: new EventTarget(),
        getElementById: id => documento.querySelector('#' + id),
        mostra: stato => {
            documento.visibilityState = stato;
            documento.dispatchEvent(new Event('visibilitychange'));
        }
    });
    sostituisciGlobale(t, 'document', documento);
    return { documento, avviso, annuncio, ricarica, contenuto };
}

const clic = nodo => nodo.dispatchEvent(new Event('click'));

/** Un'assenza dalla scheda più breve di quella che chiude il flusso. */
const ASSENZA_BREVE = CHIUSURA_NASCOSTA / 12;

/** Aggiornamenti con flussi finti, timer finti e una sessione che risponde come chiede il test. */
function prepara(t, { visibile = true, sessione = async () => ({ nonLette: 0 }) } = {}) {
    t.mock.timers.enable({ apis: ['setTimeout', 'setInterval'] });
    const flussi = [];
    const verifiche = [];
    const parti = pagina(t, { visibile });
    const aggiornamenti = creaAggiornamenti({
        documento: parti.documento,
        apri: percorso => {
            const flusso = new FlussoFinto(percorso);
            flussi.push(flusso);
            return flusso;
        },
        verifica: opzioni => {
            verifiche.push(opzioni);
            return sessione();
        },
        casuale: () => 0
    });
    const ultimo = () => flussi.at(-1);
    return { aggiornamenti, flussi, ultimo, verifiche, ...parti };
}

/** Lascia finire le letture asincrone partite dai timer. */
async function finisci() {
    for (let i = 0; i < 5; i++) await Promise.resolve();
}

async function avanza(t, ms) {
    t.mock.timers.tick(ms);
    await finisci();
}

/** Il flusso diventa attivo e il riallineamento del suo pronto finisce: le letture contano da qui. */
async function collega(t, flusso, ...viste) {
    flusso.invia('pronto');
    await avanza(t, ACCORPAMENTO);
    for (const vista of viste) vista.letture.length = 0;
}

function contatore() {
    const letture = [];
    const aggiorna = async () => { letture.push('lettura'); };
    aggiorna.letture = letture;
    return aggiorna;
}

test('un segnale rilegge solo le viste del suo argomento, una volta per i segnali ravvicinati', async t => {
    const { aggiornamenti, ultimo } = prepara(t);
    aggiornamenti.avvia();
    const richieste = contatore();
    const notifiche = contatore();
    aggiornamenti.iscrivi('richieste', richieste);
    aggiornamenti.iscrivi(['notifiche', 'comunicazioni'], notifiche);
    await collega(t, ultimo(), richieste, notifiche);

    ultimo().invia('richieste', { id: 'r1' });
    ultimo().invia('richieste', { id: 'r2' });
    await avanza(t, ACCORPAMENTO - 1);
    assert.equal(richieste.letture.length, 0, 'aspetta che i segnali vicini arrivino tutti');
    await avanza(t, 1);
    assert.equal(richieste.letture.length, 1);
    assert.equal(notifiche.letture.length, 0);

    ultimo().invia('comunicazioni', { id: 'c1' });
    await avanza(t, ACCORPAMENTO);
    assert.equal(notifiche.letture.length, 1);
});

/** Vista che registra le occasioni di ogni lettura: {@code prima} per la sua prima lettura, {@code dopo} per le altre. */
function vistaConPrima() {
    const letture = [];
    const aggiorna = async occasione => { letture.push(['dopo', occasione.automatica]); };
    const prima = async occasione => { letture.push(['prima', occasione.automatica]); };
    return { letture, aggiorna, prima };
}

test('la prima lettura lasciata agli aggiornamenti parte al pronto, una sola volta, e non conta come automatica',
    async t => {
        const { aggiornamenti, ultimo } = prepara(t);
        aggiornamenti.avvia();
        const vista = vistaConPrima();
        aggiornamenti.iscrivi('richieste', vista.aggiorna, { primaLettura: vista.prima });
        await finisci();
        assert.deepEqual(vista.letture, [], 'prima del pronto il server può non seguire ancora la pagina');

        ultimo().invia('pronto');
        await finisci();
        assert.deepEqual(vista.letture, [['prima', false]], 'parte subito, senza l’accorpamento');
        await avanza(t, PRIMA_LETTURA_ENTRO);
        assert.deepEqual(vista.letture, [['prima', false]], 'nessun riallineamento né lettura di riserva in più');

        ultimo().invia('richieste');
        await avanza(t, ACCORPAMENTO);
        assert.deepEqual(vista.letture, [['prima', false], ['dopo', true]], 'i segnali usano la rilettura della vista');
    });

test('una prima lettura non riuscita si ripete al solo ritorno sulla scheda; una riuscita resta l’unica', async t => {
    const { aggiornamenti, flussi, ultimo, documento } = prepara(t);
    aggiornamenti.avvia();
    t.mock.method(console, 'warn', () => undefined);
    const letture = { fallita: [], riuscita: [] };
    let rifiuta = true;
    // Come gli elenchi: la vista mostra il problema e, con rilancia, l’errore torna agli aggiornamenti.
    const fallita = async ({ rilancia }) => {
        letture.fallita.push(rilancia);
        if (rifiuta && rilancia) throw new Error('503');
    };
    const riuscita = async ({ rilancia }) => { letture.riuscita.push(rilancia); };
    aggiornamenti.iscrivi('comunicazioni', fallita, { primaLettura: true });
    aggiornamenti.iscrivi('comunicazioni', riuscita, { primaLettura: true });
    ultimo().invia('pronto');
    await avanza(t, ACCORPAMENTO);
    assert.deepEqual(letture, { fallita: [true], riuscita: [true] }, 'una lettura ciascuna, con rilancia');

    rifiuta = false;
    documento.mostra('hidden');
    await avanza(t, 5_000);
    documento.mostra('visible');
    await avanza(t, ACCORPAMENTO);
    assert.equal(flussi.length, 1, 'il flusso è ancora quello di prima');
    assert.equal(letture.fallita.length, 2, 'il ritorno recupera la prima lettura non riuscita');
    assert.equal(letture.riuscita.length, 1, 'la prima lettura riuscita resta l’unica');
});

test('senza pronto entro un secondo la prima lettura parte comunque, e il pronto successivo riallinea', async t => {
    const { aggiornamenti, ultimo } = prepara(t);
    aggiornamenti.avvia();
    const vista = vistaConPrima();
    aggiornamenti.iscrivi('richieste', vista.aggiorna, { primaLettura: true });
    await avanza(t, PRIMA_LETTURA_ENTRO - 1);
    assert.deepEqual(vista.letture, []);
    await avanza(t, 1);
    assert.deepEqual(vista.letture, [['dopo', false]], 'con true la prima lettura è quella della vista');

    ultimo().invia('pronto');
    await avanza(t, ACCORPAMENTO);
    assert.deepEqual(vista.letture, [['dopo', false], ['dopo', true]], 'la lettura arrivata prima del pronto si riallinea');
});

test('con il flusso già attivo la prima lettura parte subito; una vista tolta prima non legge', async t => {
    const { aggiornamenti, ultimo } = prepara(t);
    aggiornamenti.avvia();
    const tolta = vistaConPrima();
    const togli = aggiornamenti.iscrivi('richieste', tolta.aggiorna, { primaLettura: tolta.prima });
    togli();
    ultimo().invia('pronto');
    await avanza(t, PRIMA_LETTURA_ENTRO);
    assert.deepEqual(tolta.letture, []);

    const tarda = vistaConPrima();
    aggiornamenti.iscrivi('richieste', tarda.aggiorna, { primaLettura: tarda.prima });
    await finisci();
    assert.deepEqual(tarda.letture, [['prima', false]]);
});

test('il dettaglio aperto rilegge solo per la sua risorsa o per un segnale su tutto l’argomento', async t => {
    const { aggiornamenti, ultimo } = prepara(t);
    aggiornamenti.avvia();
    const dettaglio = contatore();
    aggiornamenti.iscrivi('richieste', dettaglio, { id: 'r1' });
    await collega(t, ultimo(), dettaglio);

    ultimo().invia('richieste', { id: 'r2' });
    await avanza(t, ACCORPAMENTO);
    assert.equal(dettaglio.letture.length, 0);
    ultimo().invia('richieste', { id: 'r1' });
    await avanza(t, ACCORPAMENTO);
    assert.equal(dettaglio.letture.length, 1);
    ultimo().invia('richieste');
    await avanza(t, ACCORPAMENTO);
    assert.equal(dettaglio.letture.length, 2);
});

test('il primo pronto riallinea anche le viste che hanno letto mentre il flusso si apriva', async t => {
    const { aggiornamenti, ultimo } = prepara(t);
    let sulServer = 0;
    let mostrato = null;
    const leggi = async () => { mostrato = sulServer; };
    aggiornamenti.avvia();
    aggiornamenti.iscrivi('richieste', leggi);
    await leggi();
    sulServer = 1;

    ultimo().invia('pronto');
    await avanza(t, ACCORPAMENTO);
    assert.equal(mostrato, 1, 'il cambiamento arrivato prima che il server seguisse la scheda non ha segnali');
});

test('ogni pronto, dopo una riconnessione del browser o un flusso riaperto, riallinea tutte le viste', async t => {
    const { aggiornamenti, ultimo } = prepara(t);
    const primaDelFlusso = contatore();
    aggiornamenti.iscrivi('notifiche', primaDelFlusso);
    aggiornamenti.avvia();
    const dopoIlFlusso = contatore();
    aggiornamenti.iscrivi('richieste', dopoIlFlusso);
    await collega(t, ultimo(), primaDelFlusso, dopoIlFlusso);

    ultimo().errore(0);
    ultimo().invia('pronto');
    await avanza(t, ACCORPAMENTO);
    assert.equal(primaDelFlusso.letture.length, 1, 'i segnali persi durante il calo di rete si recuperano rileggendo');
    assert.equal(dopoIlFlusso.letture.length, 1);

    await avanza(t, GUARDIA);
    const durante = contatore();
    aggiornamenti.iscrivi('contatti', durante);
    ultimo().invia('pronto');
    await avanza(t, ACCORPAMENTO);
    assert.equal(primaDelFlusso.letture.length, 2);
    assert.equal(durante.letture.length, 1, 'anche chi si è iscritto mentre il flusso si riapriva');
});

test('le viste di una pagina caricata in secondo piano rileggono quando il flusso si apre', async t => {
    const { aggiornamenti, ultimo, documento } = prepara(t, { visibile: false });
    const vista = contatore();
    aggiornamenti.iscrivi('richieste', vista);
    aggiornamenti.avvia();
    documento.mostra('visible');
    ultimo().invia('pronto');
    await avanza(t, ACCORPAMENTO);
    assert.equal(vista.letture.length, 1);
});

test('un segnale durante una lettura ne fa partire un’altra sola, subito dopo, come aggiornamento automatico', async t => {
    const { aggiornamenti, ultimo } = prepara(t);
    aggiornamenti.avvia();
    let rilascia;
    let letture = 0;
    const occasioni = [];
    aggiornamenti.iscrivi('contatti', occasione => {
        letture += 1;
        occasioni.push(occasione);
        return letture === 1 ? new Promise(fine => { rilascia = fine; }) : undefined;
    });
    ultimo().invia('pronto');

    ultimo().invia('contatti', { id: 'c1' });
    await avanza(t, ACCORPAMENTO);
    ultimo().invia('contatti', { id: 'c1' });
    await avanza(t, ACCORPAMENTO);
    ultimo().invia('contatti', { id: 'c2' });
    await avanza(t, ACCORPAMENTO);
    assert.equal(letture, 1, 'la lettura in corso non si sovrappone a un’altra');
    rilascia();
    await finisci();
    assert.equal(letture, 2, 'i segnali arrivati durante la lettura diventano una sola lettura successiva');
    assert.ok(occasioni.every(({ automatica }) => automatica), 'le letture sono aggiornamenti automatici');
});

test('un errore di una vista resta nella console e non ferma le altre', async t => {
    const { aggiornamenti, ultimo } = prepara(t);
    t.mock.method(console, 'warn', () => {});
    aggiornamenti.avvia();
    aggiornamenti.iscrivi('notifiche', async () => { throw new Error('lettura non riuscita'); });
    const altra = contatore();
    aggiornamenti.iscrivi('notifiche', altra);
    ultimo().invia('pronto');
    ultimo().invia('notifiche');
    await avanza(t, ACCORPAMENTO);
    assert.equal(altra.letture.length, 1);
    assert.equal(console.warn.mock.callCount(), 1);
});

test('la scheda nascosta chiude il flusso dopo un minuto e al ritorno lo riapre e riallinea', async t => {
    const { aggiornamenti, flussi, ultimo, documento } = prepara(t);
    aggiornamenti.avvia();
    assert.equal(ultimo().percorso, PERCORSO_EVENTI);
    const vista = contatore();
    aggiornamenti.iscrivi('richieste', vista);
    ultimo().invia('pronto');

    documento.mostra('hidden');
    await avanza(t, CHIUSURA_NASCOSTA - 1);
    assert.equal(flussi[0].chiuso, false, 'un’assenza breve non chiude il flusso');
    documento.mostra('visible');
    documento.mostra('hidden');
    await avanza(t, CHIUSURA_NASCOSTA);
    assert.equal(flussi[0].chiuso, true);
    assert.equal(flussi.length, 1, 'nascosta non riapre');

    vista.letture.length = 0;

    documento.mostra('visible');
    assert.equal(flussi.length, 2);
    ultimo().invia('pronto');
    await avanza(t, ACCORPAMENTO);
    assert.equal(vista.letture.length, 1, 'il ritorno nella scheda è una riconnessione e riallinea');
});

test('il ritorno sulla scheda con il flusso ancora aperto rilegge solo le viste con una lettura non riuscita',
    async t => {
        const { aggiornamenti, flussi, ultimo, documento } = prepara(t);
        aggiornamenti.avvia();
        const vista = contatore();
        let rifiuta = true;
        const fragile = async () => {
            fragile.letture.push('lettura');
            if (rifiuta) throw new Error('rete');
        };
        fragile.letture = [];
        t.mock.method(console, 'warn', () => undefined);
        aggiornamenti.iscrivi('richieste', vista);
        aggiornamenti.iscrivi('richieste', fragile);
        await collega(t, ultimo(), vista, fragile);

        documento.mostra('hidden');
        await avanza(t, ASSENZA_BREVE);
        documento.mostra('visible');
        await avanza(t, ACCORPAMENTO);
        assert.equal(flussi.length, 1, 'il flusso è ancora quello di prima');
        assert.equal(vista.letture.length, 0, 'senza segnali persi la vista riuscita non si rilegge');
        assert.equal(fragile.letture.length, 1, 'la vista con la lettura non riuscita si recupera');

        rifiuta = false;
        documento.mostra('hidden');
        await avanza(t, 5_000);
        documento.mostra('visible');
        await avanza(t, ACCORPAMENTO);
        assert.equal(fragile.letture.length, 2, 'recuperata ancora: la lettura precedente non era riuscita');

        documento.mostra('hidden');
        await avanza(t, ASSENZA_BREVE);
        ultimo().invia('richieste');
        documento.mostra('visible');
        await avanza(t, ACCORPAMENTO);
        assert.equal(vista.letture.length, 1, 'il segnale arrivato in secondo piano rilegge la vista una volta');
        assert.equal(fragile.letture.length, 3, 'per il segnale, non per il ritorno: ora era riuscita');
    });

test('una scheda aperta in secondo piano apre il flusso solo quando diventa visibile', t => {
    const { aggiornamenti, flussi, documento } = prepara(t, { visibile: false });
    aggiornamenti.avvia();
    assert.equal(flussi.length, 0);
    documento.mostra('visible');
    assert.equal(flussi.length, 1);
});

test('senza battito per un minuto il flusso si considera perso e si riapre', async t => {
    const { aggiornamenti, flussi, ultimo } = prepara(t);
    aggiornamenti.avvia();
    ultimo().invia('pronto');
    await avanza(t, GUARDIA - 10_000);
    ultimo().invia('battito');
    await avanza(t, GUARDIA - 1);
    assert.equal(flussi.length, 1, 'il battito tiene vivo il flusso');
    await avanza(t, 1);
    assert.equal(flussi[0].chiuso, true);
    assert.equal(flussi.length, 2);
});

test('con il flusso giù da mezzo minuto compare «Non aggiornato» e le viste rileggono ogni minuto finché torna', async t => {
    const { aggiornamenti, ultimo, avviso, annuncio } = prepara(t);
    aggiornamenti.avvia();
    const vista = contatore();
    aggiornamenti.iscrivi('notifiche', vista);
    ultimo().invia('pronto');
    await avanza(t, ACCORPAMENTO);
    vista.letture.length = 0;

    ultimo().errore(0);
    await avanza(t, RIPIEGO_DOPO - 1);
    assert.equal(avviso.hidden, true, 'un calo breve non si segnala');
    await avanza(t, 1);
    await avanza(t, ACCORPAMENTO);
    assert.equal(avviso.hidden, false);
    assert.match(annuncio.textContent, /non si aggiorna da sola/);
    assert.equal(vista.letture.length, 1);
    await avanza(t, RIPIEGO_OGNI);
    await avanza(t, ACCORPAMENTO);
    assert.equal(vista.letture.length, 2);

    ultimo().invia('pronto');
    await avanza(t, ACCORPAMENTO);
    assert.equal(avviso.hidden, true);
    assert.equal(annuncio.textContent, 'La pagina torna ad aggiornarsi da sola.');
    const lette = vista.letture.length;
    await avanza(t, RIPIEGO_OGNI * 3);
    assert.equal(vista.letture.length, lette, 'con il flusso attivo nessuna lettura periodica');
});

test('«sostituito» passa subito al ripiego e riapre il flusso al ritorno della scheda o con «Ricarica»', async t => {
    const { aggiornamenti, flussi, ultimo, avviso, ricarica, documento } = prepara(t);
    aggiornamenti.avvia();
    const vista = contatore();
    aggiornamenti.iscrivi('richieste', vista);
    ultimo().invia('pronto');

    ultimo().invia('sostituito');
    await avanza(t, ACCORPAMENTO);
    assert.equal(flussi[0].chiuso, true, 'il browser non deve riprovare da solo');
    assert.equal(avviso.hidden, false);
    assert.equal(vista.letture.length, 1);
    await avanza(t, ATTESA_MINIMA * 10);
    assert.equal(flussi.length, 1, 'non si riapre da solo');

    documento.mostra('hidden');
    documento.mostra('visible');
    assert.equal(flussi.length, 2, 'si riapre quando la scheda torna in primo piano');

    ultimo().invia('sostituito');
    clic(ricarica);
    assert.equal(flussi.length, 3, '«Ricarica» riapre subito');
    await avanza(t, ACCORPAMENTO);
    assert.ok(vista.letture.length >= 2, '«Ricarica» rilegge le viste');
});

test('un errore HTTP riprova con attesa crescente dopo aver controllato la sessione', async t => {
    const { aggiornamenti, flussi, ultimo, verifiche } = prepara(t);
    aggiornamenti.avvia();
    ultimo().errore(2);
    assert.equal(flussi.length, 1);
    await avanza(t, ATTESA_MINIMA / 2);
    assert.deepEqual(verifiche, [{ automatica: true }], 'il controllo della sessione non conta come attività');
    assert.equal(flussi.length, 2);

    ultimo().errore(2);
    await avanza(t, ATTESA_MINIMA / 2);
    assert.equal(flussi.length, 2, 'la seconda attesa è più lunga');
    await avanza(t, ATTESA_MINIMA / 2);
    assert.equal(flussi.length, 3);

    ultimo().invia('pronto');
    ultimo().errore(2);
    await avanza(t, ATTESA_MINIMA / 2);
    assert.equal(flussi.length, 4, 'dopo un pronto l’attesa riparte dal minimo');
});

test('«Ricarica» usato con la tastiera sparisce con l’avviso e il focus passa al contenuto della pagina', async t => {
    const { aggiornamenti, ultimo, avviso, annuncio, ricarica, contenuto, documento } = prepara(t);
    aggiornamenti.avvia();
    ultimo().invia('pronto');
    ultimo().invia('sostituito');
    await avanza(t, ACCORPAMENTO);
    assert.equal(avviso.hidden, false);

    ricarica.focus();
    clic(ricarica);
    ultimo().invia('pronto');
    await avanza(t, ACCORPAMENTO);
    assert.equal(avviso.hidden, true);
    assert.equal(documento.activeElement, contenuto);
    assert.deepEqual(contenuto.focus.mock.calls.map(chiamata => chiamata.arguments), [[{ preventScroll: true }]],
        'la pagina non scorre');
    assert.equal(annuncio.textContent, 'La pagina torna ad aggiornarsi da sola.');
});

test('se l’avviso sparisce da solo il focus resta dov’è', async t => {
    const { aggiornamenti, ultimo, avviso, documento } = prepara(t);
    aggiornamenti.avvia();
    ultimo().invia('pronto');
    ultimo().invia('sostituito');
    await avanza(t, ACCORPAMENTO);
    const altrove = { nome: 'campo di ricerca' };
    documento.activeElement = altrove;

    documento.mostra('hidden');
    documento.mostra('visible');
    ultimo().invia('pronto');
    await avanza(t, ACCORPAMENTO);
    assert.equal(avviso.hidden, true);
    assert.equal(documento.activeElement, altrove);
});

test('con la sessione terminata si ferma tutto, senza avviso e senza altri tentativi', async t => {
    const terminata = Object.assign(new Error('La sessione è terminata.'), { stato: 401 });
    const { aggiornamenti, flussi, ultimo, avviso, ricarica } = prepara(t, { sessione: async () => { throw terminata; } });
    aggiornamenti.avvia();
    const vista = contatore();
    aggiornamenti.iscrivi('notifiche', vista);
    ultimo().errore(2);
    await avanza(t, ATTESA_MINIMA);
    await avanza(t, RIPIEGO_DOPO + RIPIEGO_OGNI * 2);
    assert.equal(flussi.length, 1);
    assert.equal(avviso.hidden, true);
    assert.equal(vista.letture.length, 0);
    clic(ricarica);
    assert.equal(flussi.length, 1);
});

test('se la sessione finisce con «Non aggiornato» in vista l’avviso sparisce senza dire che la pagina riprende', async t => {
    let terminata = false;
    const sessione = async () => {
        if (terminata) throw Object.assign(new Error('La sessione è terminata.'), { stato: 401 });
        return { nonLette: 0 };
    };
    const { aggiornamenti, ultimo, avviso, annuncio } = prepara(t, { sessione });
    aggiornamenti.avvia();
    ultimo().invia('pronto');
    ultimo().invia('sostituito');
    await avanza(t, ACCORPAMENTO);
    assert.equal(avviso.hidden, false);

    terminata = true;
    aggiornamenti.ricarica();
    ultimo().errore(2);
    await avanza(t, ATTESA_MINIMA);
    assert.equal(avviso.hidden, true);
    assert.equal(annuncio.textContent, '');
});

test('un server irraggiungibile durante il controllo della sessione fa solo riprovare più tardi', async t => {
    const { aggiornamenti, flussi, ultimo, verifiche } = prepara(t, {
        sessione: async () => { throw new TypeError('Failed to fetch'); }
    });
    aggiornamenti.avvia();
    ultimo().errore(2);
    await avanza(t, ATTESA_MINIMA / 2);
    assert.equal(verifiche.length, 1);
    assert.equal(flussi.length, 1);
    await avanza(t, ATTESA_MINIMA);
    assert.equal(verifiche.length, 2);
});

test('il ritorno dalla cache del browser riapre il flusso', t => {
    const { aggiornamenti, flussi, documento } = prepara(t);
    aggiornamenti.avvia();
    const ripristino = new Event('pageshow');
    ripristino.persisted = true;
    documento.defaultView.dispatchEvent(ripristino);
    assert.equal(flussi[0].chiuso, true);
    assert.equal(flussi.length, 2);
});

test('iscrivi rifiuta argomenti sconosciuti e la funzione restituita toglie la vista', async t => {
    const { aggiornamenti, ultimo } = prepara(t);
    assert.throws(() => aggiornamenti.iscrivi('magazzino', () => {}), /magazzino/);
    for (const argomento of ['utenze', 'catalogo', 'monitoraggio', 'impostazioni', 'registro']) {
        assert.doesNotThrow(() => aggiornamenti.iscrivi(argomento, () => {})(), argomento);
    }
    assert.throws(() => aggiornamenti.iscrivi([], () => {}), TypeError);
    aggiornamenti.avvia();
    const vista = contatore();
    const smetti = aggiornamenti.iscrivi('richieste', vista);
    ultimo().invia('pronto');
    ultimo().invia('richieste');
    smetti();
    await avanza(t, ACCORPAMENTO);
    assert.equal(vista.letture.length, 0);
});

test('avviare due volte apre un solo flusso', t => {
    const { aggiornamenti, flussi } = prepara(t);
    aggiornamenti.avvia();
    aggiornamenti.avvia();
    assert.equal(flussi.length, 1);
});

test('le viste sanno se rileggono per un riallineamento, per un segnale o per «Ricarica» di chi usa la pagina',
    async t => {
        const { aggiornamenti, ultimo, ricarica } = prepara(t);
        aggiornamenti.avvia();
        const occasioni = [];
        aggiornamenti.iscrivi('richieste', async ({ collegato, ...occasione }) => {
            occasioni.push({ ...occasione, collegato: collegato() });
        });
        ultimo().invia('pronto');
        await avanza(t, ACCORPAMENTO);
        ultimo().invia('richieste');
        await avanza(t, ACCORPAMENTO);
        clic(ricarica);
        await avanza(t, ACCORPAMENTO);
        assert.deepEqual(occasioni, [
            { chiesta: false, segnale: false, automatica: true, rilancia: true, collegato: true },
            { chiesta: false, segnale: true, automatica: true, rilancia: true, collegato: true },
            { chiesta: true, segnale: false, automatica: false, rilancia: true, collegato: true }
        ]);
    });

test('le viste sanno se il flusso è collegato: nel ripiego dopo «sostituito» no, dal pronto successivo sì',
    async t => {
        const { aggiornamenti, ultimo, ricarica } = prepara(t);
        aggiornamenti.avvia();
        const occasioni = [];
        let delPronto;
        aggiornamenti.iscrivi('richieste', async ({ chiesta, collegato }) => {
            delPronto ??= collegato;
            occasioni.push({ chiesta, collegato: collegato() });
        });
        ultimo().invia('pronto');
        await avanza(t, ACCORPAMENTO);
        ultimo().invia('sostituito');
        assert.equal(delPronto(), false, 'una lettura partita prima di «sostituito» vede il flusso giù');
        await avanza(t, ACCORPAMENTO);
        await avanza(t, RIPIEGO_OGNI);
        await avanza(t, ACCORPAMENTO);
        clic(ricarica);
        await avanza(t, ACCORPAMENTO);
        ultimo().invia('pronto');
        await avanza(t, ACCORPAMENTO);
        assert.deepEqual(occasioni, [
            { chiesta: false, collegato: true },
            { chiesta: false, collegato: false },
            { chiesta: false, collegato: false },
            { chiesta: true, collegato: false },
            { chiesta: false, collegato: true }
        ]);
    });

test('una vista con novità da non mostrare da sola tiene «Non aggiornato» anche con il flusso attivo', async t => {
    const { aggiornamenti, ultimo, avviso, annuncio } = prepara(t);
    aggiornamenti.avvia();
    ultimo().invia('pronto');
    aggiornamenti.segnalaIndietro();
    assert.equal(avviso.hidden, false);
    assert.match(annuncio.textContent, /è cambiata mentre la usavi/);

    ultimo().errore(0);
    ultimo().invia('pronto');
    await avanza(t, ACCORPAMENTO);
    assert.equal(avviso.hidden, false, 'il ritorno del flusso non toglie l’avviso: la pagina resta indietro');
});

test('con la sessione terminata l’avviso delle novità non compare', async t => {
    const { aggiornamenti, ultimo, avviso } = prepara(t, {
        sessione: async () => { throw Object.assign(new Error('sessione'), { stato: 401 }); }
    });
    aggiornamenti.avvia();
    ultimo().errore(2);
    await avanza(t, ATTESA_MINIMA);
    aggiornamenti.segnalaIndietro();
    assert.equal(avviso.hidden, true);
});

test('un’iscrizione senza riallineamento legge solo dopo un segnale', async t => {
    const { aggiornamenti, ultimo } = prepara(t);
    aggiornamenti.avvia();
    const letture = [];
    aggiornamenti.iscrivi('richieste', async ({ automatica }) => { letture.push(automatica); }, { riallinea: false });
    ultimo().invia('pronto');
    await avanza(t, ACCORPAMENTO);
    aggiornamenti.ricarica();
    await avanza(t, ACCORPAMENTO);
    assert.deepEqual(letture, [], 'né il pronto né «Ricarica» la fanno leggere');

    ultimo().invia('richieste');
    await avanza(t, ACCORPAMENTO);
    assert.deepEqual(letture, [true], 'il segnale sì, e non conta come attività di chi usa la pagina');
});
