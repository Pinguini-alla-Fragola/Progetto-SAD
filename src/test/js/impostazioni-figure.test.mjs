/**
 * Scheda «Figure professionali» delle impostazioni del Banco: una riga per figura con nome, «Rinomina» e levetta;
 * «Nuova» con il solo nome; «Elimina la figura» solo per una figura che nessuna scheda usa, con conferma. Ogni modifica
 * salva tutto l'elenco con la revisione letta; un 409 rilegge quello in vigore. Dati sintetici.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, rispostaInSospeso, sostituisciGlobali } from './supporto/ambiente.mjs';
import { conEventi } from './supporto/documento-eventi.mjs';
import { corpoFigure, ENDPOINT_FIGURE, initFigureProfessionaliBanco } from '../../main/resources/static/js/impostazioni-figure.js';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';

const ASSISTENTE = '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0001';
const PSICOLOGO = '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0002';
const MEDIATORE = '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0003';
const NUOVA = '50000000-0000-4000-8000-000000000001';

const nodo = (tag, id, campi = {}) => Object.assign(new NodoFinto(tag, { id }), campi);
const conDato = (tag, nome, campi = {}) => {
    const risultato = Object.assign(new NodoFinto(tag), campi);
    risultato.setAttribute(`data-${nome}`, '');
    return risultato;
};

/** Il dialog nativo quanto basta: si apre, si chiude con un valore e avvisa una volta chi aspetta la chiusura. */
function dialogFinto(id) {
    const dialog = nodo('dialog', id, { open: false, returnValue: '' });
    const aggiungi = dialog.addEventListener.bind(dialog);
    dialog.addEventListener = (tipo, gestore, opzioni) => {
        if (!opzioni?.once) return aggiungi(tipo, gestore);
        const avvolto = evento => {
            dialog.removeEventListener(tipo, avvolto);
            gestore(evento);
        };
        return aggiungi(tipo, avvolto);
    };
    dialog.close = valore => {
        if (!dialog.open) return;
        dialog.open = false;
        if (valore !== undefined) dialog.returnValue = valore;
        dialog.dispatchEvent({ type: 'close' });
    };
    return dialog;
}

/** Server dell'elenco con revisione: il test può cambiarlo «da un altro account» o farlo rispondere con un errore. */
function serverFigure() {
    const stato = {
        versioneRecord: 3,
        figure: [
            { id: ASSISTENTE, nome: 'Assistente sociale', attiva: true, schede: 4 },
            { id: PSICOLOGO, nome: 'Psicologo', attiva: true, schede: 2 },
            { id: MEDIATORE, nome: 'Mediatore socio culturale', attiva: true, schede: 0 }
        ]
    };
    const risposte = { salvataggio: null };
    const rispondi = (metodo, corpo) => {
        if (metodo === 'GET') return Response.json(structuredClone(stato));
        const errore = risposte.salvataggio?.(corpo);
        if (errore) return errore;
        if (corpo.versioneRecord !== stato.versioneRecord) {
            return Response.json({ codice: 'CONFLICT', messaggio: 'Le figure professionali sono cambiate. Ricaricale e riprova.' },
                { status: 409 });
        }
        stato.figure = corpo.figure.map(figura => ({
            schede: stato.figure.find(({ id }) => id === figura.id)?.schede ?? 0,
            ...figura,
            id: figura.id ?? NUOVA
        }));
        stato.versioneRecord += 1;
        return Response.json(structuredClone(stato));
    };
    return { stato, risposte, rispondi };
}

function paginaFigure(t, server) {
    const chiamate = [];
    const iscrizioni = [];
    const sezione = nodo('section', 'impostazioni');
    const pannello = nodo('section', 'impostazioni-figure');
    pannello.closest = selettore => (selettore === '.area-panel' ? sezione : null);
    const elenco = nodo('ul', 'figure-elenco');
    elenco.setAttribute('aria-busy', 'true');
    const nuova = nodo('button', 'nuova-figura', { disabled: true });
    const riprova = nodo('button', 'riprova-figure', { hidden: true });
    const esito = nodo('p', 'figure-esito');
    const dialogo = dialogFinto('dialogo-figura');
    const form = nodo('form');
    const campo = nodo('input', null, { name: 'nome' });
    const etichetta = nodo('label');
    etichetta.append(campo);
    const elimina = conDato('button', 'elimina', { type: 'button', hidden: true });
    const annulla = conDato('button', 'annulla', { type: 'button' });
    const conferma = nodo('button', null, { type: 'submit' });
    form.elements = { namedItem: nome => (nome === 'nome' ? campo : null) };
    form.append(nodo('h2'), conDato('p', 'storico', { id: 'avviso-storico-figura' }), etichetta, elimina, annulla, conferma);
    dialogo.append(form);
    pannello.append(elenco, nuova, riprova, esito, dialogo);
    const perId = new Map([pannello, elenco, nuova, riprova, esito, dialogo].map(n => [n.id, n]));
    const body = nodo('body');
    const documento = conEventi({
        getElementById: id => perId.get(id) ?? null,
        createElement: tag => (tag === 'dialog' ? dialogFinto(null) : new NodoFinto(tag)),
        createElementNS: (_, tag) => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) }),
        body,
        activeElement: null
    });
    sostituisciGlobali(t, {
        document: documento,
        fetch: async (url, opzioni = {}) => {
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
            const metodo = opzioni.method ?? 'GET';
            const corpo = opzioni.body ? JSON.parse(opzioni.body) : undefined;
            chiamate.push({ metodo, url, corpo });
            return server.rispondi(metodo, corpo);
        }
    });
    const attendi = () => attendiGiri(6);
    const righe = () => elenco.children.map(riga => ({
        nome: riga.querySelector('h3').textContent,
        spenta: riga.classList.contains('figura-spenta'),
        accesa: riga.querySelector('.leva').getAttribute('aria-checked') === 'true'
    }));
    const riga = nome => elenco.children.find(voce => voce.querySelector('h3').textContent === nome);
    return {
        chiamate, iscrizioni, elenco, nuova, riprova, esito, dialogo, form, campo, elimina, annulla, conferma, documento,
        righe,
        salvataggi: () => chiamate.filter(({ metodo }) => metodo === 'PUT'),
        avvia: async () => {
            await initFigureProfessionaliBanco({
                documento,
                segui: (argomento, aggiorna) => { iscrizioni.push({ argomento, aggiorna }); return () => {}; }
            });
            await attendi();
        },
        leva: nome => riga(nome).querySelector('.leva'),
        rinomina: nome => riga(nome).querySelector('.btn'),
        clic: async pulsante => {
            pulsante.dispatch('click');
            await attendi();
        },
        /** Scrive il nome nella finestra aperta e la conferma. */
        salvaNome: async nome => {
            campo.value = nome;
            await form.dispatch('submit');
            await attendi();
        },
        /** Risponde alla conferma dell'eliminazione, che è un dialog creato al momento. */
        rispondiConferma: async valore => {
            const finestra = documento._dialog;
            finestra.returnValue = valore;
            finestra.close();
            await attendi();
        },
        segnale: async () => {
            await Promise.all(iscrizioni.map(({ aggiorna }) => aggiorna({ automatica: true, segnale: true })));
            await attendi();
        },
        nuovaApertura: async () => {
            pubblica(EVENTI.IMPOSTAZIONI_SBLOCCATE, null, documento);
            await attendi();
        }
    };
}

test('il corpo del salvataggio: tutto l’elenco con la revisione, una figura nuova senza identificativo', () => {
    assert.deepEqual(corpoFigure([
        { id: ASSISTENTE, nome: 'Assistente sociale', attiva: false, schede: 4 }, { nome: 'Educatrice', attiva: true }
    ], 7), {
        figure: [{ id: ASSISTENTE, nome: 'Assistente sociale', attiva: false }, { nome: 'Educatrice', attiva: true }],
        versioneRecord: 7
    });
});

test('all’apertura si leggono le figure: una riga per figura con nome, «Rinomina» e levetta, senza altro testo', async t => {
    const pagina = paginaFigure(t, serverFigure());
    await pagina.avvia();
    assert.deepEqual(pagina.chiamate.map(({ metodo, url }) => [metodo, url]), [['GET', ENDPOINT_FIGURE]]);
    assert.deepEqual(pagina.righe().map(({ nome }) => nome), ['Assistente sociale', 'Psicologo', 'Mediatore socio culturale']);
    const prima = pagina.elenco.children[0];
    assert.deepEqual(prima.children.map(figlio => figlio.tagName), ['H3', 'DIV'], 'solo il nome e le azioni');
    assert.equal(pagina.rinomina('Psicologo').textContent, 'Rinomina');
    assert.equal(pagina.rinomina('Psicologo').getAttribute('aria-label'), 'Rinomina Psicologo');
    assert.equal(pagina.leva('Psicologo').getAttribute('role'), 'switch');
    assert.equal(pagina.leva('Psicologo').getAttribute('aria-label'), 'Psicologo: si può scegliere');
    assert.equal(pagina.nuova.disabled, false);
    assert.equal(pagina.elenco.getAttribute('aria-busy'), null);
    assert.deepEqual(pagina.iscrizioni.map(({ argomento }) => argomento), ['impostazioni']);
});

test('la levetta spegne e riaccende una figura salvando tutto l’elenco con la revisione letta', async t => {
    const server = serverFigure();
    const pagina = paginaFigure(t, server);
    await pagina.avvia();
    pagina.leva('Psicologo').focus();
    await pagina.clic(pagina.leva('Psicologo'));

    assert.deepEqual(pagina.salvataggi().at(-1).corpo, { versioneRecord: 3, figure: [
        { id: ASSISTENTE, nome: 'Assistente sociale', attiva: true }, { id: PSICOLOGO, nome: 'Psicologo', attiva: false },
        { id: MEDIATORE, nome: 'Mediatore socio culturale', attiva: true }] });
    assert.deepEqual(pagina.righe()[1], { nome: 'Psicologo', spenta: true, accesa: false });
    assert.equal(pagina.documento.activeElement, pagina.leva('Psicologo'), 'il fuoco resta sulla levetta');

    await pagina.clic(pagina.leva('Psicologo'));
    assert.equal(pagina.salvataggi().at(-1).corpo.versioneRecord, 4, 'la prossima parte dalla nuova revisione');
    assert.deepEqual(pagina.righe()[1], { nome: 'Psicologo', spenta: false, accesa: true });
});

test('un errore del server sulla levetta va nell’esito e la levetta resta com’era', async t => {
    const server = serverFigure();
    server.risposte.salvataggio = () => Response.json({ codice: 'BAD_REQUEST', messaggio: 'Controlla',
        campi: { figure: 'Lascia attiva almeno una figura: senza, gli operatori non possono inviare la scheda.' } },
    { status: 400 });
    const pagina = paginaFigure(t, server);
    await pagina.avvia();
    await pagina.clic(pagina.leva('Assistente sociale'));
    assert.equal(pagina.esito.textContent,
        'Lascia attiva almeno una figura: senza, gli operatori non possono inviare la scheda.');
    assert.deepEqual(pagina.righe()[0], { nome: 'Assistente sociale', spenta: false, accesa: true });
    assert.equal(pagina.leva('Assistente sociale').disabled, false);
});

test('«Nuova» apre la finestra con il solo nome; «Aggiungi» mette la figura in fondo all’elenco', async t => {
    const pagina = paginaFigure(t, serverFigure());
    await pagina.avvia();
    await pagina.clic(pagina.nuova);
    assert.equal(pagina.dialogo.open, true);
    assert.equal(pagina.dialogo.querySelector('h2').textContent, 'Nuova figura professionale');
    assert.equal(pagina.conferma.textContent, 'Aggiungi');
    assert.equal(pagina.elimina.hidden, true, 'una figura nuova non si elimina');
    assert.equal(pagina.campo.value, '');
    assert.equal(pagina.documento.activeElement, pagina.campo);

    await pagina.salvaNome('   ');
    assert.equal(pagina.salvataggi().length, 0, 'senza nome non parte nulla');
    assert.equal(pagina.campo.getAttribute('aria-invalid'), 'true');
    assert.equal(pagina.campo.parentElement.querySelector('.picus-errore').textContent, 'Indica il nome della figura.');

    await pagina.salvaNome('  Educatore   professionale ');
    assert.deepEqual(pagina.salvataggi().at(-1).corpo.figure.at(-1), { nome: 'Educatore professionale', attiva: true },
        'una figura nuova non ha identificativo, e il nome si scrive senza spazi in più');
    assert.equal(pagina.dialogo.open, false);
    assert.deepEqual(pagina.righe().map(({ nome }) => nome),
        ['Assistente sociale', 'Psicologo', 'Mediatore socio culturale', 'Educatore professionale']);
    assert.equal(pagina.esito.textContent, 'Figura aggiunta: Educatore professionale.');
    assert.equal(pagina.documento.activeElement, pagina.nuova);
});

test('un nome già usato resta nella finestra, accanto al campo, finché non si corregge', async t => {
    const server = serverFigure();
    server.risposte.salvataggio = corpo => (corpo.figure.at(-1).nome === 'Psicologo'
        ? Response.json({ codice: 'BAD_REQUEST', messaggio: 'Controlla',
            campi: { 'figure[3].nome': 'C\'è già una figura con questo nome.' } }, { status: 400 })
        : null);
    const pagina = paginaFigure(t, server);
    await pagina.avvia();
    await pagina.clic(pagina.nuova);
    await pagina.salvaNome('Psicologo');
    assert.equal(pagina.dialogo.open, true, 'la finestra resta aperta');
    assert.equal(pagina.campo.parentElement.querySelector('.picus-errore').textContent, 'C\'è già una figura con questo nome.');
    assert.equal(pagina.righe().length, 3);

    await pagina.salvaNome('Psicologa');
    assert.equal(pagina.dialogo.open, false);
    assert.equal(pagina.righe().at(-1).nome, 'Psicologa');
});

test('«Rinomina» cambia solo il nome; senza cambi non salva; «Annulla» chiude senza salvare', async t => {
    const pagina = paginaFigure(t, serverFigure());
    await pagina.avvia();
    await pagina.clic(pagina.rinomina('Psicologo'));
    assert.equal(pagina.dialogo.querySelector('h2').textContent, 'Rinomina la figura');
    const avviso = pagina.dialogo.querySelector('[data-storico]');
    assert.equal(avviso.hidden, false);
    assert.match(avviso.textContent, /2 schede già inviate.*Excel.*trimestri chiusi/);
    assert.equal(pagina.conferma.textContent, 'Salva');
    assert.equal(pagina.campo.value, 'Psicologo');
    assert.equal(pagina.elimina.hidden, true, 'una figura usata in qualche scheda non si elimina, si spegne');

    await pagina.salvaNome('Psicologo');
    assert.equal(pagina.dialogo.open, false);
    assert.equal(pagina.salvataggi().length, 0, 'lo stesso nome non salva nulla');

    await pagina.clic(pagina.rinomina('Psicologo'));
    await pagina.clic(pagina.annulla);
    assert.equal(pagina.dialogo.open, false);
    assert.equal(pagina.salvataggi().length, 0);

    await pagina.clic(pagina.rinomina('Psicologo'));
    await pagina.salvaNome('Psicologa o psicologo');
    assert.deepEqual(pagina.salvataggi().at(-1).corpo.figure[1], { id: PSICOLOGO, nome: 'Psicologa o psicologo', attiva: true });
    assert.equal(pagina.righe()[1].nome, 'Psicologa o psicologo');
    assert.equal(pagina.esito.textContent, 'Nome salvato.');
    assert.equal(pagina.documento.activeElement, pagina.rinomina('Psicologa o psicologo'));
});

test('una figura che nessuna scheda usa si elimina da «Rinomina», dopo la conferma', async t => {
    const pagina = paginaFigure(t, serverFigure());
    await pagina.avvia();
    await pagina.clic(pagina.rinomina('Mediatore socio culturale'));
    assert.equal(pagina.elimina.hidden, false);

    await pagina.clic(pagina.elimina);
    assert.equal(pagina.dialogo.open, false, 'la finestra del nome si chiude e chiede conferma');
    const conferma = pagina.documento._dialog;
    assert.notEqual(conferma, pagina.dialogo);
    assert.match(conferma.textContent, /Eliminare «Mediatore socio culturale»\?/);
    await pagina.rispondiConferma('annulla');
    assert.equal(pagina.salvataggi().length, 0, '«Indietro» non elimina');

    await pagina.clic(pagina.rinomina('Mediatore socio culturale'));
    await pagina.clic(pagina.elimina);
    await pagina.rispondiConferma('conferma');
    assert.deepEqual(pagina.salvataggi().at(-1).corpo.figure.map(({ id }) => id), [ASSISTENTE, PSICOLOGO]);
    assert.deepEqual(pagina.righe().map(({ nome }) => nome), ['Assistente sociale', 'Psicologo']);
    assert.equal(pagina.esito.textContent, 'Figura eliminata: Mediatore socio culturale.');
});

test('se nel frattempo una scheda ha dichiarato la figura, l’eliminazione dice perché non si può e rilegge', async t => {
    const server = serverFigure();
    const testo = '«Mediatore socio culturale» è dichiarata in una scheda: non si può eliminare, si può disattivare. '
        + 'Ricarica le figure e riprova.';
    server.risposte.salvataggio = () => {
        server.stato.figure[2].schede = 1;
        return Response.json({ codice: 'CONFLICT', messaggio: testo }, { status: 409 });
    };
    const pagina = paginaFigure(t, server);
    await pagina.avvia();
    await pagina.clic(pagina.rinomina('Mediatore socio culturale'));
    await pagina.clic(pagina.elimina);
    await pagina.rispondiConferma('conferma');
    assert.equal(pagina.esito.textContent, testo);
    assert.equal(pagina.righe().length, 3, 'la figura resta');

    server.risposte.salvataggio = null;
    await pagina.clic(pagina.rinomina('Mediatore socio culturale'));
    assert.equal(pagina.elimina.hidden, true, 'ora che una scheda la usa, si può solo spegnere');
});

test('con l’elenco cambiato da un altro account (409) si rilegge quello in vigore e lo si dice', async t => {
    const server = serverFigure();
    const pagina = paginaFigure(t, server);
    await pagina.avvia();
    server.stato.versioneRecord = 9;
    server.stato.figure[0].nome = 'Assistente sociale e familiare';
    await pagina.clic(pagina.rinomina('Psicologo'));
    await pagina.salvaNome('Psicologa');

    assert.equal(pagina.dialogo.open, false, 'la finestra si chiude: l’elenco è cambiato');
    assert.equal(pagina.righe()[0].nome, 'Assistente sociale e familiare');
    assert.equal(pagina.righe()[1].nome, 'Psicologo', 'la modifica non è passata');
    assert.match(pagina.esito.textContent, /^Un altro account del Banco ha cambiato le figure nel frattempo/);
    await pagina.clic(pagina.leva('Psicologo'));
    assert.equal(pagina.salvataggi().at(-1).corpo.versioneRecord, 9, 'si riparte dalla revisione riletta');
});

/**
 * Trattiene la prossima lettura finché il test non la consegna. Con {@code fotografia} la risposta è quella del momento
 * della richiesta (una GET lenta che arriva tardi); senza, il server la prepara alla consegna (una GET partita prima
 * di un cambio e servita dopo).
 */
function trattieniLettura(server, { fotografia = false } = {}) {
    const originale = server.rispondi;
    const sospesa = rispostaInSospeso();
    let richiesta = null;
    server.rispondi = (metodo, corpo) => {
        if (metodo !== 'GET') return originale(metodo, corpo);
        server.rispondi = originale;
        richiesta = { pronta: fotografia ? originale(metodo, corpo) : null };
        return sospesa.risposta;
    };
    return {
        partita: () => richiesta !== null,
        consegna: async () => {
            sospesa.consegna(richiesta.pronta ?? originale('GET'));
            await attendiGiri(6);
        }
    };
}

/** Il segnale di un cambio senza aspettarne la fine: la rilettura può restare in volo. */
const segnaleInVolo = async pagina => {
    for (const { aggiorna } of pagina.iscrizioni) void aggiorna({ automatica: true, segnale: true });
    await attendiGiri(6);
};

test('se durante la conferma un altro account rinomina la figura, l’eliminazione non tocca quella rinominata', async t => {
    const server = serverFigure();
    const pagina = paginaFigure(t, server);
    await pagina.avvia();
    await pagina.clic(pagina.rinomina('Mediatore socio culturale'));
    await pagina.clic(pagina.elimina);
    assert.match(pagina.documento._dialog.textContent, /Eliminare «Mediatore socio culturale»\?/);

    server.stato.figure[2].nome = 'Educatore';
    server.stato.versioneRecord += 1;
    await pagina.segnale();
    assert.equal(pagina.righe()[2].nome, 'Educatore', 'la rilettura automatica arriva mentre si conferma');

    await pagina.rispondiConferma('conferma');
    assert.equal(pagina.salvataggi().at(-1).corpo.versioneRecord, 3,
        'la conferma vale per l’elenco su cui è stata chiesta: il server risponde 409');
    assert.deepEqual(server.stato.figure.map(({ nome }) => nome), ['Assistente sociale', 'Psicologo', 'Educatore']);
    assert.deepEqual(pagina.righe().map(({ nome }) => nome), ['Assistente sociale', 'Psicologo', 'Educatore']);
    assert.match(pagina.esito.textContent, /^Un altro account del Banco ha cambiato le figure nel frattempo/);
});

test('anche con una rilettura già in volo quando si apre la conferma, l’eliminazione usa la revisione confermata', async t => {
    const server = serverFigure();
    const pagina = paginaFigure(t, server);
    await pagina.avvia();
    const lettura = trattieniLettura(server);
    await segnaleInVolo(pagina);
    assert.equal(lettura.partita(), true);

    await pagina.clic(pagina.rinomina('Mediatore socio culturale'));
    await pagina.clic(pagina.elimina);
    server.stato.figure[2].nome = 'Educatore';
    server.stato.versioneRecord += 1;
    await lettura.consegna();
    assert.equal(pagina.righe()[2].nome, 'Educatore');

    await pagina.rispondiConferma('conferma');
    assert.equal(pagina.salvataggi().at(-1).corpo.versioneRecord, 3);
    assert.equal(server.stato.figure.length, 3, 'la figura rinominata resta');
    assert.match(pagina.esito.textContent, /^Un altro account del Banco ha cambiato le figure nel frattempo/);
});

test('una rilettura lenta partita prima di un salvataggio non riporta a video lo stato di prima', async t => {
    const server = serverFigure();
    const pagina = paginaFigure(t, server);
    await pagina.avvia();
    const lettura = trattieniLettura(server, { fotografia: true });
    await segnaleInVolo(pagina);

    await pagina.clic(pagina.leva('Psicologo'));
    assert.equal(server.stato.versioneRecord, 4);
    assert.deepEqual(pagina.righe()[1], { nome: 'Psicologo', spenta: true, accesa: false });

    await lettura.consegna();
    assert.deepEqual(pagina.righe()[1], { nome: 'Psicologo', spenta: true, accesa: false },
        'la risposta della revisione 3 arriva dopo il salvataggio della 4 e non conta più');
    await pagina.clic(pagina.leva('Assistente sociale'));
    assert.equal(pagina.salvataggi().at(-1).corpo.versioneRecord, 4, 'la modifica dopo parte dalla revisione 4');
    assert.equal(pagina.salvataggi().at(-1).corpo.figure[1].attiva, false);
});

test('un cambio di un altro account si vede da solo, ma non con la finestra aperta', async t => {
    const server = serverFigure();
    const pagina = paginaFigure(t, server);
    await pagina.avvia();
    server.stato.figure.push({ id: NUOVA, nome: 'Educatore professionale', attiva: true, schede: 0 });
    server.stato.versioneRecord += 1;

    await pagina.clic(pagina.nuova);
    await pagina.segnale();
    assert.equal(pagina.righe().length, 3, 'con la finestra aperta l’elenco non cambia sotto gli occhi');
    await pagina.clic(pagina.annulla);

    await pagina.segnale();
    assert.equal(pagina.righe().at(-1).nome, 'Educatore professionale');
});

test('se le figure non si leggono compare «Riprova», che le rilegge', async t => {
    const server = serverFigure();
    const leggi = server.rispondi;
    let guasto = true;
    server.rispondi = (metodo, corpo) => (guasto && metodo === 'GET'
        ? Response.json({ messaggio: 'Il monitoraggio non è disponibile in questo momento.' }, { status: 503 })
        : leggi(metodo, corpo));
    const pagina = paginaFigure(t, server);
    await pagina.avvia();
    assert.equal(pagina.riprova.hidden, false);
    assert.equal(pagina.nuova.hidden, true);
    assert.equal(pagina.esito.textContent, 'Il monitoraggio non è disponibile in questo momento.');

    guasto = false;
    await pagina.clic(pagina.riprova);
    assert.equal(pagina.riprova.hidden, true);
    assert.equal(pagina.nuova.hidden, false);
    assert.equal(pagina.righe().length, 3);
});
