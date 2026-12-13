/*
 * Anteprima degli allegati di una comunicazione: un clic sull'allegato lo apre in una finestra sopra la pagina, senza
 * scaricarlo. Le immagini si vedono e si ingrandiscono, i PDF si leggono come immagini delle pagine preparate dal
 * server, il testo come testo semplice; Scarica resta sempre a portata e «indietro» chiude la finestra. Il DOM è quello
 * minimo condiviso dai test dell'interfaccia e il server è simulato.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiChe, attendiGiri, rispostaInSospeso, sostituisciGlobali } from './supporto/ambiente.mjs';
import {
    TESTO_MOSTRATO, VisoreAllegati, allegatoDa, avvisoAltrePagine, clicPerAnteprima, collegaAnteprimeAllegati,
    descrizioneAllegato, modoAnteprima, percorsoAllegato, testoMostrato
} from '../../main/resources/static/js/anteprima-allegati.js';

/** Elemento con quel poco di geometria che usa l'ingrandimento delle immagini. */
class ElementoFinto extends NodoFinto {
    style = {};
    clientWidth = 800;
    clientHeight = 600;
    scrollWidth = 800;
    scrollHeight = 600;
    getBoundingClientRect() { return { left: 0, top: 0, width: 400, height: 300 }; }
}

/** Dialog nativo ridotto: si apre modale e, chiuso, avvisa chi ascolta «close». */
class DialogFinto extends ElementoFinto {
    open = false;
    showModal() { this.open = true; }
    close() {
        if (!this.open) return;
        this.open = false;
        this.dispatchEvent({ type: 'close' });
    }
}

function installaDocumento(t) {
    const body = new ElementoFinto('body');
    const documento = {
        body,
        activeElement: body,
        createElement: tag => (tag === 'dialog' ? new DialogFinto(tag) : new ElementoFinto(tag)),
        createElementNS: (_, tag) => new ElementoFinto(tag)
    };
    sostituisciGlobali(t, { document: documento });
    return documento;
}

/** Finestra con la sola cronologia: pushState aggiunge una voce, back la toglie e avvisa con popstate. */
function finestraFinta() {
    const voci = [{ pagina: true }];
    const ascoltatori = new Set();
    return {
        voci,
        tornate: 0,
        history: {
            get state() { return voci.at(-1); },
            pushState(stato) { voci.push(stato); },
            back() {
                this.tornate = (this.tornate ?? 0) + 1;
                voci.pop();
            }
        },
        addEventListener: (tipo, fn) => { if (tipo === 'popstate') ascoltatori.add(fn); },
        removeEventListener: (tipo, fn) => { if (tipo === 'popstate') ascoltatori.delete(fn); },
        /** Il tasto o il gesto «indietro» del browser. */
        indietro() {
            voci.pop();
            for (const fn of [...ascoltatori]) fn({ state: voci.at(-1) });
        },
        get ascoltatori() { return ascoltatori.size; }
    };
}

function collegamento({ id, nome, tipo, dimensione }) {
    const a = new ElementoFinto('a');
    a.dataset.anteprimaAllegato = id;
    a.dataset.allegatoTipo = tipo;
    a.dataset.allegatoDimensione = dimensione;
    a.setAttribute('download', nome);
    a.href = percorsoAllegato(id);
    return a;
}

const PDF = { id: 'a-pdf', nome: 'Calendario.pdf', tipo: 'PDF', dimensione: '20,7 KB' };
const PNG = { id: 'a-png', nome: 'Locandina.png', tipo: 'PNG', dimensione: '685,5 KB' };
const TXT = { id: 'a-txt', nome: 'Istruzioni.txt', tipo: 'TXT', dimensione: '243 B' };

/** Pagina con gli allegati come li scrive il template, più quelli passati. */
function pagina(...allegati) {
    const radice = new ElementoFinto('main');
    const collegamenti = allegati.map(collegamento);
    radice.append(...collegamenti);
    return { radice, collegamenti };
}

/** Server simulato: le risposte per indirizzo; le chiamate restano registrate. */
function simulaServer(t, risposte) {
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni = {}) => {
        chiamate.push({ url, signal: opzioni.signal });
        const risposta = risposte[url];
        if (!risposta) throw new Error('richiesta non prevista dal test: ' + url);
        return typeof risposta === 'function' ? risposta() : risposta;
    });
    return chiamate;
}

const clic = (opzioni = {}) => {
    const evento = { type: 'click', button: 0, defaultPrevented: false, ...opzioni };
    evento.preventDefault = () => { evento.defaultPrevented = true; };
    return evento;
};
const tasto = (key, opzioni = {}) => {
    const evento = { type: 'keydown', key, ...opzioni };
    evento.preventDefault = () => { evento.prevenuto = true; };
    return evento;
};
const parte = (dialog, selettore) => dialog.querySelector(selettore);
const pagineDi = n => Array.from({ length: n }, () => ({ larghezza: 1190, altezza: 1683 }));

/* ---------------------------------------------------------------- funzioni pure */

test('ogni tipo ammesso ha il suo modo; un tipo sconosciuto non si apre in anteprima', () => {
    assert.equal(modoAnteprima('PNG'), 'immagine');
    assert.equal(modoAnteprima('JPEG'), 'immagine');
    assert.equal(modoAnteprima('PDF'), 'pagine');
    assert.equal(modoAnteprima('TXT'), 'testo');
    assert.equal(modoAnteprima('ZIP'), null);
    assert.equal(modoAnteprima(undefined), null);
});

test('indirizzo dell’allegato con l’identificativo codificato', () => {
    assert.equal(percorsoAllegato('a b/c'), '/api/comunicazioni/allegati/a%20b%2Fc');
});

test('la riga sotto il nome dice tipo, peso e, quando si sanno, le pagine', () => {
    assert.equal(descrizioneAllegato(PDF), 'PDF · 20,7 KB');
    assert.equal(descrizioneAllegato(PDF, 1), 'PDF · 20,7 KB · 1 pagina');
    assert.equal(descrizioneAllegato(PDF, 12), 'PDF · 20,7 KB · 12 pagine');
    assert.equal(descrizioneAllegato({ tipo: 'TXT', dimensione: '' }), 'TXT');
});

test('un testo lungo si taglia alla fine di una riga; uno corto resta com’è', () => {
    assert.deepEqual(testoMostrato('breve'), { testo: 'breve', tagliato: false });
    assert.deepEqual(testoMostrato('riga uno\nriga due\nriga tre', 15), { testo: 'riga uno', tagliato: true });
    assert.deepEqual(testoMostrato('x'.repeat(20), 10), { testo: 'x'.repeat(10), tagliato: true }, 'senza a capo');
    const lungo = ('a'.repeat(99) + '\n').repeat(1001);
    const { testo, tagliato } = testoMostrato(lungo);
    assert.equal(tagliato, true);
    assert.ok(testo.length <= TESTO_MOSTRATO && testo.endsWith('a'), 'l’ultima riga è intera');
});

test('l’avviso dice quante pagine si vedono e quante sono', () => {
    assert.equal(avvisoAltrePagine(60, 50), 'Qui ci sono le prime 50 pagine su 60: per leggere le altre scarica il file.');
});

test('solo il clic semplice col tasto principale apre l’anteprima; gli altri fanno ciò che fa il browser', () => {
    assert.equal(clicPerAnteprima(clic()), true);
    for (const opzioni of [{ button: 1 }, { ctrlKey: true }, { metaKey: true }, { shiftKey: true }, { altKey: true },
        { defaultPrevented: true }]) {
        assert.equal(clicPerAnteprima(clic(opzioni)), false, JSON.stringify(opzioni));
    }
});

test('i dati dell’allegato si leggono dal suo collegamento', () => {
    assert.deepEqual(allegatoDa(collegamento(PNG)), PNG);
});

/* ---------------------------------------------------------------- collegamento alla pagina */

test('si collegano solo gli allegati con un tipo che si mostra; Ctrl+clic resta uno scaricamento', t => {
    const documento = installaDocumento(t);
    simulaServer(t, {});
    const strano = collegamento({ id: 'a-zip', nome: 'archivio.zip', tipo: 'ZIP', dimensione: '1 KB' });
    const { radice, collegamenti } = pagina(PNG, TXT);
    radice.append(strano);

    assert.equal(collegaAnteprimeAllegati(radice, { finestra: finestraFinta() }), 2);
    assert.equal(strano.eventi.click, undefined, 'un tipo sconosciuto resta un collegamento qualsiasi');

    const conCtrl = clic({ ctrlKey: true });
    collegamenti[0].dispatchEvent(conCtrl);
    assert.equal(conCtrl.defaultPrevented, false);
    assert.equal(documento.body.querySelector('dialog'), null);
});

test('il clic apre la finestra sull’allegato: nome, riga, Scarica, posizione e immagine intera', t => {
    const documento = installaDocumento(t);
    const finestra = finestraFinta();
    const { radice, collegamenti } = pagina(PDF, PNG, TXT);
    simulaServer(t, { [percorsoAllegato(PDF.id) + '/pagine']: () => Response.json({ totale: 1, pagine: pagineDi(1) }) });
    collegaAnteprimeAllegati(radice, { finestra });

    const evento = clic();
    collegamenti[1].dispatchEvent(evento);
    const dialog = documento.body.querySelector('dialog');

    assert.equal(evento.defaultPrevented, true, 'niente scaricamento');
    assert.equal(dialog.open, true);
    assert.equal(dialog.className, 'anteprima-allegato');
    assert.equal(parte(dialog, '#' + dialog.getAttribute('aria-labelledby')).textContent, 'Locandina.png');
    assert.equal(parte(dialog, '#' + dialog.getAttribute('aria-describedby')).textContent, 'PNG · 685,5 KB');
    const scarica = parte(dialog, '.anteprima-scarica');
    assert.equal(scarica.href, '/api/comunicazioni/allegati/a-png');
    assert.equal(scarica.getAttribute('download'), 'Locandina.png');
    assert.equal(scarica.getAttribute('aria-label'), 'Scarica Locandina.png');
    assert.equal(parte(dialog, '.anteprima-chiudi').autofocus, true);
    assert.equal(parte(dialog, '.anteprima-posizione').textContent, '2 di 3');
    assert.equal(parte(dialog, '.anteprima-scorri').hidden, false);
    assert.equal(parte(dialog, '.anteprima-corpo').dataset.modo, 'immagine');
    const immagine = parte(dialog, 'button.anteprima-zoom img');
    assert.equal(immagine.src, '/api/comunicazioni/allegati/a-png');
    assert.equal(immagine.alt, 'Locandina.png');
    assert.deepEqual(finestra.voci.at(-1), { pagina: true, anteprimaAllegato: true });
});

test('con un solo allegato non ci sono frecce né spostamenti da tastiera', t => {
    const documento = installaDocumento(t);
    const { radice, collegamenti } = pagina(PNG);
    collegaAnteprimeAllegati(radice, { finestra: finestraFinta() });
    collegamenti[0].dispatchEvent(clic());
    const dialog = documento.body.querySelector('dialog');

    assert.equal(parte(dialog, '.anteprima-scorri').hidden, true);
    const freccia = tasto('ArrowRight');
    dialog.dispatchEvent(freccia);
    assert.equal(freccia.prevenuto, undefined);
});

/* ---------------------------------------------------------------- PDF */

test('PDF: le pagine arrivano come immagini con lo spazio riservato; oltre le 50 lo si dice', async t => {
    const documento = installaDocumento(t);
    const chiamate = simulaServer(t, {
        '/api/comunicazioni/allegati/a-pdf/pagine': () => Response.json({ totale: 60, pagine: pagineDi(50) })
    });
    new VisoreAllegati([PDF], { finestra: finestraFinta() }).apri(0);
    const dialog = documento.body.querySelector('dialog');
    assert.equal(parte(dialog, '.anteprima-stato').textContent, 'Caricamento dell’anteprima…');

    await attendiChe(() => parte(dialog, 'ol.anteprima-pagine'), 'elenco delle pagine');
    const pagine = parte(dialog, 'ol.anteprima-pagine').children;
    assert.equal(pagine.length, 50);
    const prima = pagine[0].children[0];
    assert.equal(prima.src, '/api/comunicazioni/allegati/a-pdf/pagine/1');
    assert.equal(prima.alt, 'Pagina 1 di 60');
    assert.deepEqual([prima.width, prima.height, prima.loading], [1190, 1683, 'lazy']);
    assert.equal(pagine[49].children[0].src, '/api/comunicazioni/allegati/a-pdf/pagine/50');
    assert.equal(parte(dialog, '.anteprima-avviso').textContent, avvisoAltrePagine(60, 50));
    assert.equal(parte(dialog, '.anteprima-descrizione').textContent, 'PDF · 20,7 KB · 60 pagine');
    assert.equal(chiamate.length, 1, 'le immagini le chiede il browser, pagina per pagina');
});

test('PDF: una pagina che non arriva si dice e si riprova senza ricaricare le altre', async t => {
    const documento = installaDocumento(t);
    simulaServer(t, { '/api/comunicazioni/allegati/a-pdf/pagine': () => Response.json({ totale: 2, pagine: pagineDi(2) }) });
    new VisoreAllegati([PDF], { finestra: finestraFinta() }).apri(0);
    const dialog = documento.body.querySelector('dialog');
    await attendiChe(() => parte(dialog, 'ol.anteprima-pagine'), 'elenco delle pagine');
    const [voce, altra] = parte(dialog, 'ol.anteprima-pagine').children;
    const seconda = altra.children[0];

    voce.children[0].dispatchEvent({ type: 'error' });
    assert.equal(voce.querySelector('.anteprima-pagina-guasta p').textContent, 'La pagina 1 non si è caricata.');
    voce.querySelector('button').dispatchEvent({ type: 'click' });

    const nuova = voce.querySelector('img');
    assert.equal(nuova.src, '/api/comunicazioni/allegati/a-pdf/pagine/1?tentativo=1');
    assert.equal(nuova.hidden, true, 'finché non arriva resta il riquadro con «Riprova»');
    nuova.dispatchEvent({ type: 'load' });
    assert.deepEqual(voce.children, [nuova]);
    assert.equal(nuova.hidden, false);
    assert.equal(altra.children[0], seconda);
});

test('PDF: una pagina che non arriva lo annuncia senza togliere il fuoco a chi usa altri comandi', async t => {
    const documento = installaDocumento(t);
    simulaServer(t, { '/api/comunicazioni/allegati/a-pdf/pagine': () => Response.json({ totale: 2, pagine: pagineDi(2) }) });
    new VisoreAllegati([PDF], { finestra: finestraFinta() }).apri(0);
    const dialog = documento.body.querySelector('dialog');
    await attendiChe(() => parte(dialog, 'ol.anteprima-pagine'), 'elenco delle pagine');
    const scarica = parte(dialog, '.anteprima-scarica');
    scarica.focus();

    const seconda = parte(dialog, 'ol.anteprima-pagine').children[1];
    seconda.children[0].dispatchEvent({ type: 'error' });

    assert.equal(documento.activeElement, scarica, 'Invio scarica ancora il file');
    assert.equal(parte(dialog, '[role="status"]').textContent, 'La pagina 2 non si è caricata.');
});

test('PDF: dopo «Riprova» il fuoco resta nella finestra, che la pagina arrivi o no', async t => {
    const documento = installaDocumento(t);
    simulaServer(t, { '/api/comunicazioni/allegati/a-pdf/pagine': () => Response.json({ totale: 1, pagine: pagineDi(1) }) });
    new VisoreAllegati([PDF], { finestra: finestraFinta() }).apri(0);
    const dialog = documento.body.querySelector('dialog');
    await attendiChe(() => parte(dialog, 'ol.anteprima-pagine'), 'elenco delle pagine');
    const voce = parte(dialog, 'ol.anteprima-pagine').children[0];
    voce.children[0].dispatchEvent({ type: 'error' });

    const ritenta = voce.querySelector('button');
    ritenta.focus();
    ritenta.dispatchEvent({ type: 'click' });
    assert.equal(ritenta.getAttribute('aria-disabled'), 'true');
    assert.equal(ritenta.textContent, 'Caricamento…');
    assert.equal(documento.activeElement, ritenta, 'il pulsante resta finché non si sa com’è andata');
    ritenta.dispatchEvent({ type: 'click' });
    assert.equal(voce.querySelectorAll('img').length, 1, 'un secondo clic non chiede la pagina un’altra volta');

    voce.querySelector('img').dispatchEvent({ type: 'error' });
    const ancora = voce.querySelector('button');
    assert.notEqual(ancora, ritenta);
    assert.equal(documento.activeElement, ancora, 'di nuovo «Riprova», nello stesso posto');

    ancora.dispatchEvent({ type: 'click' });
    const arrivata = voce.querySelector('img');
    assert.equal(arrivata.src, '/api/comunicazioni/allegati/a-pdf/pagine/1?tentativo=2');
    arrivata.dispatchEvent({ type: 'load' });
    assert.deepEqual(voce.children, [arrivata]);
    assert.equal(documento.activeElement, parte(dialog, '.anteprima-scarica'), 'il fuoco va su Scarica, sempre in vista');
    assert.equal(parte(dialog, '[role="status"]').textContent, 'Pagina 1 caricata.');
});

test('PDF: con il server occupato si mostra il suo messaggio e si offre lo scaricamento', async t => {
    const documento = installaDocumento(t);
    const messaggio = 'Anteprima non disponibile in questo momento: riprova tra poco';
    simulaServer(t, {
        '/api/comunicazioni/allegati/a-pdf/pagine': () => Response.json(
            { codice: 'SERVICE_UNAVAILABLE', messaggio, campi: {} }, { status: 503 })
    });
    new VisoreAllegati([PDF], { finestra: finestraFinta() }).apri(0);
    const dialog = documento.body.querySelector('dialog');

    await attendiChe(() => parte(dialog, '.anteprima-guasta'), 'anteprima non disponibile');
    assert.equal(parte(dialog, '.anteprima-guasta p').textContent, messaggio);
    const scarica = parte(dialog, '.anteprima-guasta a');
    assert.equal(scarica.href, '/api/comunicazioni/allegati/a-pdf');
    assert.equal(scarica.getAttribute('download'), 'Calendario.pdf');
    assert.equal(parte(dialog, '[role="status"]').textContent, messaggio);
});

test('PDF: un altro errore dice solo che l’anteprima non si vede, senza dettagli del server', async t => {
    const documento = installaDocumento(t);
    simulaServer(t, {
        '/api/comunicazioni/allegati/a-pdf/pagine': () => Response.json(
            { codice: 'NOT_FOUND', messaggio: 'Comunicazione o allegato non trovati', campi: {} }, { status: 404 })
    });
    new VisoreAllegati([PDF], { finestra: finestraFinta() }).apri(0);
    const dialog = documento.body.querySelector('dialog');

    await attendiChe(() => parte(dialog, '.anteprima-guasta'), 'anteprima non disponibile');
    assert.equal(parte(dialog, '.anteprima-guasta p').textContent,
        'Non riusciamo a mostrare l’anteprima di questo file. Puoi scaricarlo.');
});

/* ---------------------------------------------------------------- testo e immagini */

test('testo: si legge come testo semplice, mai come markup', async t => {
    const documento = installaDocumento(t);
    simulaServer(t, {
        '/api/comunicazioni/allegati/a-txt': () => new Response('<b>uno</b>\ndue', { headers: { 'Content-Type': 'text/plain' } })
    });
    new VisoreAllegati([TXT], { finestra: finestraFinta() }).apri(0);
    const dialog = documento.body.querySelector('dialog');

    await attendiChe(() => parte(dialog, 'pre.anteprima-testo'), 'testo mostrato');
    const testo = parte(dialog, 'pre.anteprima-testo');
    assert.equal(testo.textContent, '<b>uno</b>\ndue');
    assert.equal(testo.children.length, 0, 'nessun elemento creato dal contenuto del file');
    assert.equal(parte(dialog, '.anteprima-avviso'), null);
});

test('passando a un altro allegato la lettura in corso si annulla e non scrive nella finestra', async t => {
    const documento = installaDocumento(t);
    const lenta = rispostaInSospeso();
    const chiamate = simulaServer(t, { '/api/comunicazioni/allegati/a-txt': () => lenta.risposta });
    new VisoreAllegati([TXT, PNG], { finestra: finestraFinta() }).apri(0);
    const dialog = documento.body.querySelector('dialog');
    await attendiChe(() => chiamate.length === 1, 'lettura del testo partita');

    dialog.dispatchEvent(tasto('ArrowRight'));
    assert.equal(chiamate[0].signal.aborted, true);
    lenta.consegna(new Response('tardi'));
    await attendiGiri();

    assert.equal(parte(dialog, 'pre.anteprima-testo'), null);
    assert.equal(parte(dialog, '.anteprima-corpo').dataset.modo, 'immagine');
});

test('immagine: un clic la ingrandisce e un altro la adatta; ingrandita, le frecce non cambiano allegato', t => {
    const documento = installaDocumento(t);
    new VisoreAllegati([PNG, TXT], { finestra: finestraFinta() }).apri(0);
    const dialog = documento.body.querySelector('dialog');
    const corpo = parte(dialog, '.anteprima-corpo');
    const zoom = parte(dialog, 'button.anteprima-zoom');
    const immagine = zoom.children[0];
    immagine.naturalWidth = 3000;
    immagine.dispatchEvent({ type: 'load' });
    assert.equal(zoom.disabled, false);

    zoom.dispatchEvent({ type: 'click', detail: 0 });
    assert.equal(zoom.getAttribute('aria-pressed'), 'true');
    assert.equal(zoom.getAttribute('aria-label'), 'Adatta l’immagine allo spazio');
    assert.equal(corpo.classList.contains('ingrandita'), true);
    assert.equal(immagine.style.width, '2000px', 'al massimo due volte e mezzo lo spazio');
    dialog.dispatchEvent(tasto('ArrowRight'));
    assert.equal(parte(dialog, '.anteprima-posizione').textContent, '1 di 2');

    zoom.dispatchEvent({ type: 'click', detail: 0 });
    assert.equal(zoom.getAttribute('aria-pressed'), 'false');
    assert.equal(corpo.classList.contains('ingrandita'), false);
    assert.equal(immagine.style.width, '');
});

for (const [larghezza, altezza] of [[1800, 1000], [128, 64]]) {
    test('caricamento ritardato del PNG ' + larghezza + ' × ' + altezza + ': zoom, fuoco e freccia destra', async t => {
        const documento = installaDocumento(t);
        simulaServer(t, { '/api/comunicazioni/allegati/a-txt': () => new Response('testo') });
        new VisoreAllegati([PNG, TXT], { finestra: finestraFinta() }).apri(0);
        const dialog = documento.body.querySelector('dialog');
        const zoom = parte(dialog, 'button.anteprima-zoom');
        const immagine = zoom.children[0];
        const chiudi = parte(dialog, '.anteprima-chiudi');
        chiudi.focus();
        assert.equal(zoom.disabled, true);
        for (const detail of [0, 1]) zoom.dispatchEvent({ type: 'click', detail });
        assert.equal(zoom.getAttribute('aria-pressed'), 'false');
        assert.equal(immagine.style.width, undefined);

        Object.assign(immagine, { naturalWidth: larghezza, naturalHeight: altezza });
        immagine.dispatchEvent({ type: 'load' });
        assert.equal(zoom.disabled, larghezza <= immagine.clientWidth);
        assert.equal(immagine.style.width, undefined);
        assert.equal(documento.activeElement, chiudi);
        dialog.dispatchEvent(tasto('ArrowRight'));
        await attendiChe(() => parte(dialog, 'pre.anteprima-testo'), 'testo mostrato');
        assert.equal(documento.activeElement, chiudi);
    });
}

test('un’immagine già alle sue dimensioni vere non offre l’ingrandimento', t => {
    const documento = installaDocumento(t);
    new VisoreAllegati([PNG], { finestra: finestraFinta() }).apri(0);
    const zoom = parte(documento.body.querySelector('dialog'), 'button.anteprima-zoom');
    const immagine = zoom.children[0];
    Object.assign(immagine, { naturalWidth: 300, naturalHeight: 200, clientWidth: 300, clientHeight: 200 });

    immagine.dispatchEvent({ type: 'load' });

    assert.equal(zoom.disabled, true);
});

test('un’immagine che non si carica lascia lo scaricamento, con il fuoco se era sull’immagine', t => {
    const documento = installaDocumento(t);
    new VisoreAllegati([PNG], { finestra: finestraFinta() }).apri(0);
    const dialog = documento.body.querySelector('dialog');
    const immagine = parte(dialog, 'button.anteprima-zoom img');
    immagine.naturalWidth = 1800;
    immagine.dispatchEvent({ type: 'load' });
    parte(dialog, 'button.anteprima-zoom').focus();

    parte(dialog, 'button.anteprima-zoom img').dispatchEvent({ type: 'error' });

    const scarica = parte(dialog, '.anteprima-guasta a');
    assert.equal(scarica.href, '/api/comunicazioni/allegati/a-png');
    assert.equal(documento.activeElement, scarica);
});

test('la risposta tardiva di un’immagine lasciata non tocca l’allegato aperto dopo', async t => {
    const documento = installaDocumento(t);
    simulaServer(t, { '/api/comunicazioni/allegati/a-txt': () => new Response('testo') });
    new VisoreAllegati([PNG, TXT], { finestra: finestraFinta() }).apri(0);
    const dialog = documento.body.querySelector('dialog');
    const lasciata = parte(dialog, 'button.anteprima-zoom img');

    dialog.dispatchEvent(tasto('ArrowRight'));
    await attendiChe(() => parte(dialog, 'pre.anteprima-testo'), 'testo mostrato');
    lasciata.dispatchEvent({ type: 'error' });
    lasciata.dispatchEvent({ type: 'load' });

    assert.equal(parte(dialog, '.anteprima-nome').textContent, 'Istruzioni.txt');
    assert.equal(parte(dialog, 'pre.anteprima-testo').textContent, 'testo');
    assert.equal(parte(dialog, '.anteprima-guasta'), null);
    assert.equal(parte(dialog, '.anteprima-scarica').href, '/api/comunicazioni/allegati/a-txt');
});

/* ---------------------------------------------------------------- frecce e chiusura */

test('le frecce scorrono gli allegati nell’ordine della pagina e si fermano ai bordi', async t => {
    const documento = installaDocumento(t);
    simulaServer(t, {
        '/api/comunicazioni/allegati/a-pdf/pagine': () => Response.json({ totale: 1, pagine: pagineDi(1) }),
        '/api/comunicazioni/allegati/a-txt': () => new Response('testo')
    });
    new VisoreAllegati([PDF, PNG, TXT], { finestra: finestraFinta() }).apri(0);
    const dialog = documento.body.querySelector('dialog');
    const posizione = () => parte(dialog, '.anteprima-posizione').textContent;
    const [precedente, successivo] = parte(dialog, '.anteprima-scorri').querySelectorAll('button');

    assert.equal(precedente.disabled, true);
    dialog.dispatchEvent(tasto('ArrowLeft'));
    assert.equal(posizione(), '1 di 3');
    dialog.dispatchEvent(tasto('ArrowRight', { ctrlKey: true }));
    assert.equal(posizione(), '1 di 3', 'con Ctrl la freccia resta al browser');

    successivo.dispatchEvent({ type: 'click' });
    assert.equal(posizione(), '2 di 3');
    const destra = tasto('ArrowRight');
    dialog.dispatchEvent(destra);
    assert.equal(destra.prevenuto, true);
    assert.equal(posizione(), '3 di 3');
    assert.equal(successivo.disabled, true);
    assert.equal(parte(dialog, '.anteprima-nome').textContent, 'Istruzioni.txt');
    await attendiChe(() => parte(dialog, 'pre.anteprima-testo'), 'testo mostrato');
});

test('arrivati a un’estremità il fuoco passa alla freccia opposta, e ← e → continuano senza Tab', async t => {
    const documento = installaDocumento(t);
    simulaServer(t, { '/api/comunicazioni/allegati/a-txt': () => new Response('testo') });
    new VisoreAllegati([PNG, TXT], { finestra: finestraFinta() }).apri(0);
    const dialog = documento.body.querySelector('dialog');
    const posizione = () => parte(dialog, '.anteprima-posizione').textContent;
    const [precedente, successivo] = parte(dialog, '.anteprima-scorri').querySelectorAll('button');

    successivo.focus();
    successivo.dispatchEvent({ type: 'click' });
    assert.equal(posizione(), '2 di 2');
    assert.equal(successivo.disabled, true);
    assert.equal(documento.activeElement, precedente);

    dialog.dispatchEvent(tasto('ArrowLeft'));
    assert.equal(posizione(), '1 di 2');
    assert.equal(documento.activeElement, successivo);
    await attendiGiri();
});

test('se il fuoco era nel contenuto lasciato, va sulla freccia che porta ancora da qualche parte', t => {
    const documento = installaDocumento(t);
    simulaServer(t, { '/api/comunicazioni/allegati/a-txt': () => new Response('testo') });
    new VisoreAllegati([PNG, TXT, PNG], { finestra: finestraFinta() }).apri(0);
    const dialog = documento.body.querySelector('dialog');
    const [, successivo] = parte(dialog, '.anteprima-scorri').querySelectorAll('button');
    const chiudi = parte(dialog, '.anteprima-chiudi');

    const immagine = parte(dialog, 'button.anteprima-zoom img');
    immagine.naturalWidth = 1800;
    immagine.dispatchEvent({ type: 'load' });
    parte(dialog, 'button.anteprima-zoom').focus();
    dialog.dispatchEvent(tasto('ArrowRight'));
    assert.equal(documento.activeElement, successivo);

    chiudi.focus();
    dialog.dispatchEvent(tasto('ArrowRight'));
    assert.equal(documento.activeElement, chiudi, 'un comando che resta utilizzabile tiene il fuoco');
});

test('Chiudi toglie la finestra, la voce di cronologia e rimette il fuoco sull’allegato', t => {
    const documento = installaDocumento(t);
    const finestra = finestraFinta();
    const { radice, collegamenti } = pagina(PNG);
    collegaAnteprimeAllegati(radice, { finestra });
    collegamenti[0].dispatchEvent(clic());
    const dialog = documento.body.querySelector('dialog');
    const fuoco = [];
    collegamenti[0].focus = opzioni => fuoco.push(opzioni);

    parte(dialog, '.anteprima-chiudi').dispatchEvent({ type: 'click' });

    assert.equal(dialog.open, false);
    assert.equal(documento.body.querySelector('dialog'), null);
    assert.equal(finestra.history.tornate, 1, 'la voce aggiunta all’apertura si toglie');
    assert.deepEqual(finestra.voci, [{ pagina: true }]);
    assert.equal(finestra.ascoltatori, 0);
    assert.deepEqual(fuoco, [{ preventScroll: true }]);
});

test('«indietro» chiude la finestra senza lasciare la pagina', t => {
    const documento = installaDocumento(t);
    const finestra = finestraFinta();
    new VisoreAllegati([PNG], { finestra }).apri(0);
    const dialog = documento.body.querySelector('dialog');

    finestra.indietro();

    assert.equal(dialog.open, false);
    assert.equal(documento.body.querySelector('dialog'), null);
    assert.equal(finestra.history.tornate, undefined, 'la voce l’ha già tolta il browser');
    assert.deepEqual(finestra.voci, [{ pagina: true }]);
});

test('un clic sul velo intorno chiude; uno dentro la finestra no', t => {
    const documento = installaDocumento(t);
    new VisoreAllegati([PNG], { finestra: finestraFinta() }).apri(0);
    const dialog = documento.body.querySelector('dialog');

    dialog.dispatchEvent({ type: 'click', target: parte(dialog, '.anteprima-corpo') });
    assert.equal(dialog.open, true);
    dialog.dispatchEvent({ type: 'click', target: dialog });
    assert.equal(dialog.open, false);
});

test('chiudendo durante la lettura di un PDF la lettura si annulla', async t => {
    const documento = installaDocumento(t);
    const lenta = rispostaInSospeso();
    const chiamate = simulaServer(t, { '/api/comunicazioni/allegati/a-pdf/pagine': () => lenta.risposta });
    const visore = new VisoreAllegati([PDF], { finestra: finestraFinta() });
    visore.apri(0);
    await attendiChe(() => chiamate.length === 1, 'lettura delle pagine partita');

    visore.chiudi();

    assert.equal(chiamate[0].signal.aborted, true);
    assert.equal(documento.body.querySelector('dialog'), null);
});
