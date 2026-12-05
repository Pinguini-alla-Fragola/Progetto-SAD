import { api } from './area-client.js';

const form = typeof document !== 'undefined' ? document.getElementById('richiestaForm') : null;
if (form) {
const campi = document.getElementById('campi-invio');
const button = document.getElementById('btnInvia');
const errore = document.getElementById('errore-invio');
const incerto = document.getElementById('invio-incerto');
const nuovo = document.getElementById('nuovo-invio');
const precedenti = document.getElementById('invii-precedenti');
const campoNucleo = document.getElementById('campo-persone-nucleo');
const personeNucleo = form.elements.namedItem('personeNucleo');
// Il conteggio vale solo per un nucleo: per una persona il campo sparisce e, disattivato, non blocca la validazione.
const mostraNucleo = () => {
    const nucleo = form.elements.tipoDestinatario.value === 'NUCLEO';
    campoNucleo.hidden = !nucleo;
    if (personeNucleo) personeNucleo.disabled = !nucleo;
};
form.addEventListener('change', event => {
    if (event.target.name === 'tipoDestinatario') mostraNucleo();
});
form.addEventListener('reset', () => queueMicrotask(mostraNucleo));
mostraNucleo();
const ERRORE_NUCLEO = 'Indica un numero intero di persone, almeno 1';
const MASSIMO_INTERO = 2_147_483_647;
/** Codice del 503 che certifica il rifiuto prima della scrittura (#313): solo con questo la richiesta non esiste. */
const RICHIESTA_NON_REGISTRATA = 'RICHIESTA_NON_REGISTRATA';
// Stessa regola e stesso testo del server: un valore non intero o minore di 1 non parte.
const conteggioNonValido = () => {
    if (!personeNucleo || personeNucleo.disabled) return false;
    if (personeNucleo.validity?.badInput) return true;
    if (personeNucleo.value === '') return false;
    const numero = Number(personeNucleo.value);
    return !Number.isInteger(numero) || numero < 1 || numero > MASSIMO_INTERO;
};
const segnalaNucleo = () => {
    document.getElementById('errore-personeNucleo').textContent = ERRORE_NUCLEO;
    personeNucleo.setAttribute('aria-invalid', 'true');
};
personeNucleo?.addEventListener('input', () => {
    personeNucleo.removeAttribute('aria-invalid');
    document.getElementById('errore-personeNucleo').textContent = '';
});
// La validazione del browser ferma l'invio prima del gestore: il testo accanto al campo resta quello del server.
personeNucleo?.addEventListener('invalid', () => { if (conteggioNonValido()) segnalaNucleo(); });
const chiaveMemoria = 'picus:invio-pendente:' + form.dataset.utente;
// Il token renderizzato appartiene alla sessione che ha aperto il modulo.
const csrf = {
    headerName: form.dataset.csrfHeader,
    token: form.elements.namedItem(form.dataset.csrfParametro)?.value
};
let invio;
let occupato = false;
let sessioneDaRicaricare = false;

function leggiRiferimenti() {
    const salvati = JSON.parse(sessionStorage.getItem(chiaveMemoria));
    // Le pagine aperte prima dell’aggiornamento salvavano un singolo riferimento.
    const riferimenti = Array.isArray(salvati) ? salvati : salvati ? [{ ...salvati, attivo: true }] : [];
    if (riferimenti.some(rif => !rif || !/^[0-9a-f-]{36}$/i.test(rif.chiave) || !/^[0-9a-f]{64}$/.test(rif.impronta) || typeof rif.attivo !== 'boolean')) {
        throw new Error('Riferimento di invio non leggibile. Verifica le tue richieste prima di inviarne un’altra.');
    }
    return riferimenti;
}

function salvaRiferimenti(riferimenti) {
    if (riferimenti.length) sessionStorage.setItem(chiaveMemoria, JSON.stringify(riferimenti));
    else sessionStorage.removeItem(chiaveMemoria);
}

async function preparaInvio() {
    const dati = {
        misuraId: Number(form.elements.misuraId.value),
        tipoDestinatario: form.elements.tipoDestinatario.value,
        comuneCodice: form.elements.comuneCodice.value,
        description: form.elements.description.value.trim() || null
    };
    // La chiave si omette per una persona o se il campo è vuoto: il server rifiuta un conteggio fuori dal nucleo.
    const persone = personeNucleo?.value ?? '';
    if (dati.tipoDestinatario === 'NUCLEO' && persone !== '') dati.personeNucleo = Number(persone);
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(JSON.stringify(dati)));
    const impronta = [...new Uint8Array(digest)].map(byte => byte.toString(16).padStart(2, '0')).join('');
    const riferimenti = leggiRiferimenti();
    const attivo = riferimenti.find(rif => rif.attivo);
    if (attivo && attivo.impronta !== impronta) {
        throw new Error('C’è un invio da verificare. Reinserisci gli stessi dati o scegli «Ho verificato, inizia una nuova richiesta».');
    }
    const precedente = attivo ?? riferimenti.find(rif => rif.impronta === impronta);
    const chiave = precedente?.chiave || crypto.randomUUID();
    // Conserva solo riferimento e impronta: la descrizione non viene salvata nel browser.
    const altri = riferimenti.filter(rif => rif.chiave !== chiave);
    salvaRiferimenti([...altri, { chiave, impronta, attivo: true }]);
    return { chiave, dati, incerto: !!precedente, altri };
}

nuovo.addEventListener('click', () => {
    if (occupato || sessioneDaRicaricare) return;
    try {
        salvaRiferimenti(leggiRiferimenti().map(rif => ({ ...rif, attivo: false })));
    } catch {
        errore.textContent = 'Impossibile conservare il riferimento. Ricarica la pagina prima di iniziare una nuova richiesta.';
        return;
    }
    invio = undefined;
    form.reset();
    errore.textContent = '';
    incerto.hidden = true;
    precedenti.hidden = false;
    campi.disabled = false;
    button.textContent = 'Invia richiesta';
    form.elements.misuraId.focus();
});

form.addEventListener('submit', async event => {
    event.preventDefault();
    if (occupato || sessioneDaRicaricare) return;
    if (conteggioNonValido()) {
        segnalaNucleo();
        personeNucleo.focus();
        return;
    }
    occupato = true;
    button.disabled = true;
    nuovo.disabled = true;
    try {
        invio ??= await preparaInvio();
    } catch (causa) {
        errore.textContent = causa.message + ' Se la memoria del browser è disabilitata, abilitala per proteggere l’invio dai duplicati.';
        occupato = false;
        button.disabled = false;
        nuovo.disabled = false;
        return;
    }
    errore.textContent = '';
    for (const nodo of form.querySelectorAll('[aria-invalid]')) nodo.removeAttribute('aria-invalid');
    for (const nodo of form.querySelectorAll('.picus-errore')) nodo.textContent = '';
    campi.disabled = true;
    button.disabled = true;
    button.textContent = 'Registrazione in corso…';
    try {
        const richiesta = await api('/api/richieste', {
            method: 'POST', body: invio.dati, headers: { 'Idempotency-Key': invio.chiave }, csrf
        });
        salvaRiferimenti(invio.altri);
        form.hidden = true;
        document.getElementById('invio-intestazione').hidden = true;
        document.getElementById('conferma-misura').textContent = form.elements.misuraId.selectedOptions[0].textContent;
        document.getElementById('conferma-comune').textContent = form.elements.comuneCodice.selectedOptions[0].textContent;
        document.getElementById('linkDettaglio').href = '/richieste/' + encodeURIComponent(richiesta.id);
        const conferma = document.getElementById('conferma');
        conferma.hidden = false;
        conferma.focus();
    } catch (causa) {
        errore.textContent = causa.stato ? causa.message : 'Connessione interrotta. Riprova per verificare l’invio senza creare duplicati.';
        // Il backend restituisce un precedente invio prima dei controlli di catalogo:
        // un 400 con gli stessi dati certifica quindi che non è stato registrato.
        // Un 503 con il codice concordato col back-end dice lo stesso: il controllo della descrizione non ha risposto
        // e la richiesta non è stata creata, quindi il modulo resta compilato e modificabile. Ogni altro 503 può
        // arrivare anche dopo il salvataggio: la chiave si conserva e il nuovo tentativo verifica lo stesso invio.
        sessioneDaRicaricare = [401, 403].includes(causa.stato);
        if (sessioneDaRicaricare) {
            errore.textContent = 'La sessione potrebbe essere cambiata. Ricarica la pagina o accedi di nuovo prima di inviare.';
        }
        const nonRegistrata = causa.stato === 400 || (causa.stato === 503 && causa.codice === RICHIESTA_NON_REGISTRATA);
        if (nonRegistrata || (!invio.incerto && [401, 403, 429].includes(causa.stato))) {
            salvaRiferimenti(invio.altri);
            precedenti.hidden = invio.altri.length === 0;
            invio = undefined;
            campi.disabled = sessioneDaRicaricare;
            incerto.hidden = true;
        } else {
            invio.incerto = true;
            incerto.hidden = false;
        }
        // Un errore che non appartiene a un campo del modulo (per esempio un dato non ammesso) va nel messaggio generale.
        const senzaCampo = [];
        for (const [nome, testo] of Object.entries(causa.campi || {})) {
            const messaggio = document.getElementById('errore-' + nome);
            if (messaggio) messaggio.textContent = testo;
            else senzaCampo.push(testo);
            form.querySelector('[name="' + CSS.escape(nome) + '"]')?.setAttribute('aria-invalid', 'true');
        }
        if (senzaCampo.length) errore.textContent = [errore.textContent, ...senzaCampo].join(' ');
        form.querySelector('[aria-invalid]')?.focus();
        button.textContent = invio ? 'Riprova lo stesso invio' : 'Invia richiesta';
    } finally {
        occupato = false;
        button.disabled = sessioneDaRicaricare;
        nuovo.disabled = sessioneDaRicaricare;
    }
});

try {
    if (!form.dataset.utente || !csrf.headerName || !csrf.token) {
        throw new Error('Sessione non disponibile. Ricarica la pagina o accedi di nuovo.');
    }
    const riferimenti = leggiRiferimenti();
    if (riferimenti.some(rif => rif.attivo)) {
        incerto.hidden = false;
        button.textContent = 'Verifica lo stesso invio';
    }
    precedenti.hidden = !riferimenti.some(rif => !rif.attivo);
    campi.disabled = false;
    button.disabled = false;
    document.getElementById('avvio-invio').hidden = true;
} catch (causa) {
    errore.textContent = causa.message;
}
}
