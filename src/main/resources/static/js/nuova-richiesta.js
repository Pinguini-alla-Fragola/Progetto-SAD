import { api } from './area-client.js';
import { registraErrore } from './registro-errori.js';

const RIFERIMENTO_ALTERATO = 'Il riferimento di un invio precedente non è leggibile. Controlla in «Le mie richieste» se è '
    + 'già stato registrato, poi scegli «Ho verificato, inizia una nuova richiesta».';

const ERRORE_NUCLEO = 'Indica un numero intero di persone, almeno 1';
const MASSIMO_INTERO = 2_147_483_647;
const DESCRIZIONE_SOSPESA = 'Descrizione non compilabile al momento per un disservizio. '
    + 'Puoi inviare la richiesta senza descrizione.';
/** Codice del 503 che certifica il rifiuto prima della scrittura (#313): solo con questo la richiesta non esiste. */
const RICHIESTA_NON_REGISTRATA = 'RICHIESTA_NON_REGISTRATA';

/** Un invio da chiarire prima di procedere: il messaggio dice già che cosa fare. */
class InvioDaVerificare extends Error {}

// La forma che il server accetta in Idempotency-Key: UUID canonico 8-4-4-4-12, maiuscole o minuscole.
const UUID_CANONICO = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

const riferimentoValido = rif => rif !== null && typeof rif === 'object'
    && typeof rif.chiave === 'string' && UUID_CANONICO.test(rif.chiave)
    && typeof rif.impronta === 'string' && /^[0-9a-f]{64}$/.test(rif.impronta) && typeof rif.attivo === 'boolean';

/**
 * Modulo della nuova richiesta. Un invio senza risposta si ripete con lo stesso riferimento, che resta nella memoria
 * della scheda, così il server non registra due volte la stessa richiesta.
 */
export function avviaNuovaRichiesta(form = document.getElementById('richiestaForm')) {
    if (!form) return;
    const campi = document.getElementById('campi-invio');
    const button = document.getElementById('btnInvia');
    const errore = document.getElementById('errore-invio');
    const incerto = document.getElementById('invio-incerto');
    const nuovo = document.getElementById('nuovo-invio');
    const precedenti = document.getElementById('invii-precedenti');
    const campoNucleo = document.getElementById('campo-persone-nucleo');
    const personeNucleo = form.elements.namedItem('personeNucleo');
    const descrizione = form.elements.description;
    const avvisoDescrizione = document.getElementById('descrizione-sospesa');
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
    // Presente finché l'utente non conferma di aver controllato le richieste dopo un riferimento alterato.
    const chiaveVerifica = 'picus:invio-da-verificare:' + form.dataset.utente;
    // Il token renderizzato appartiene alla sessione che ha aperto il modulo.
    const csrf = {
        headerName: form.dataset.csrfHeader,
        token: form.elements.namedItem(form.dataset.csrfParametro)?.value
    };
    let invio;
    let occupato = false;
    let sessioneDaRicaricare = false;
    // Riferimento alterato visto da questa pagina, anche se la scheda non ha potuto annotarlo.
    let daVerificare = false;
    // Vale l'ultima verifica della descrizione: le risposte arrivate tardi da verifiche superate si scartano.
    let verificheDescrizione = 0;

    /**
     * I riferimenti validi salvati nella scheda. Se il valore è stato alterato (non è JSON o non ha la forma attesa)
     * restano quelli validi, e si annota che serve una verifica: l'invio di cui si è perso il riferimento potrebbe
     * essere già registrato, quindi una chiave nuova parte solo dopo «Ho verificato».
     */
    function leggiRiferimenti() {
        const testo = sessionStorage.getItem(chiaveMemoria);
        let salvati = null;
        try {
            salvati = JSON.parse(testo);
        } catch (causa) {
            registraErrore('Riferimento di invio non leggibile nella memoria della scheda', causa);
        }
        // Le pagine aperte prima dell’aggiornamento salvavano un singolo riferimento.
        const elenco = Array.isArray(salvati) ? salvati
            : salvati !== null && typeof salvati === 'object' ? [{ ...salvati, attivo: true }] : [];
        const riferimenti = elenco.filter(riferimentoValido);
        const forma = Array.isArray(salvati) || (salvati !== null && typeof salvati === 'object');
        if ((testo !== null && !forma) || riferimenti.length !== elenco.length) {
            daVerificare = true;
            try {
                // Prima l'annotazione: se non si può scrivere, il valore alterato resta e si riconosce al prossimo avvio.
                sessionStorage.setItem(chiaveVerifica, '1');
                salvaRiferimenti(riferimenti);
            } catch (causa) {
                registraErrore('Verifica dell’invio non annotata nella memoria della scheda', causa);
            }
        }
        return riferimenti;
    }

    const verificaRichiesta = () => daVerificare || sessionStorage.getItem(chiaveVerifica) !== null;

    /**
     * Con l'oscuramento attivo e il servizio che lo esegue fermo il server non accetta descrizioni: il campo si chiude
     * con un avviso e la richiesta si invia senza. Se la verifica non risponde il campo resta aperto, perché il server
     * rifiuta comunque una descrizione che non può oscurare.
     */
    async function verificaDescrizione() {
        const url = form.dataset.verificaDescrizione;
        if (!url) return;
        const verifica = ++verificheDescrizione;
        try {
            // Con un'intestazione api() non condivide la lettura: dopo un rifiuto serve una risposta nuova, non quella
            // della verifica ancora in corso partita prima dell'invio.
            const { descrizioneCompilabile } = await api(url, { headers: { 'Cache-Control': 'no-cache' } });
            if (verifica !== verificheDescrizione) return;
            descrizione.disabled = descrizioneCompilabile === false;
            avvisoDescrizione.textContent = descrizione.disabled ? DESCRIZIONE_SOSPESA : '';
        } catch (causa) {
            registraErrore('Verifica della descrizione non riuscita', causa);
        }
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
            // Con il campo chiuso per un disservizio la richiesta parte senza descrizione.
            description: descrizione.disabled ? null : descrizione.value.trim() || null
        };
        // La chiave si omette per una persona o se il campo è vuoto: il server rifiuta un conteggio fuori dal nucleo.
        const persone = personeNucleo?.value ?? '';
        if (dati.tipoDestinatario === 'NUCLEO' && persone !== '') dati.personeNucleo = Number(persone);
        const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(JSON.stringify(dati)));
        const impronta = [...new Uint8Array(digest)].map(byte => byte.toString(16).padStart(2, '0')).join('');
        const riferimenti = leggiRiferimenti();
        const attivo = riferimenti.find(rif => rif.attivo);
        if (attivo && attivo.impronta !== impronta) {
            throw new InvioDaVerificare('C’è un invio da verificare. Reinserisci gli stessi dati o scegli «Ho verificato, inizia una nuova richiesta».');
        }
        const precedente = attivo ?? riferimenti.find(rif => rif.impronta === impronta);
        // Ripetere un invio con il suo riferimento è sicuro; una chiave nuova aspetta la verifica.
        if (!precedente && verificaRichiesta()) throw new InvioDaVerificare(RIFERIMENTO_ALTERATO);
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
            sessionStorage.removeItem(chiaveVerifica);
            daVerificare = false;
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
            errore.textContent = causa instanceof InvioDaVerificare ? causa.message
                : causa.message + ' Se la memoria del browser è disabilitata, abilitala per proteggere l’invio dai duplicati.';
            // Il messaggio rimanda a «Ho verificato, inizia una nuova richiesta»: il pulsante deve essere in vista.
            if (causa instanceof InvioDaVerificare) incerto.hidden = false;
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
            const descrizioneRifiutata = causa.stato === 503 && causa.codice === RICHIESTA_NON_REGISTRATA;
            const nonRegistrata = causa.stato === 400 || descrizioneRifiutata;
            // Il servizio di oscuramento può essersi fermato dopo l'apertura del modulo: si controlla di nuovo il campo.
            if (descrizioneRifiutata) void verificaDescrizione();
            if (nonRegistrata || (!invio.incerto && [401, 403, 429].includes(causa.stato))) {
                salvaRiferimenti(invio.altri);
                precedenti.hidden = invio.altri.length === 0;
                invio = undefined;
                campi.disabled = sessioneDaRicaricare;
                // Un riferimento alterato aspetta ancora la verifica: «Ho verificato» resta disponibile.
                incerto.hidden = !verificaRichiesta();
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
        if (verificaRichiesta()) {
            incerto.hidden = false;
            errore.textContent = RIFERIMENTO_ALTERATO;
        }
        precedenti.hidden = !riferimenti.some(rif => !rif.attivo);
        campi.disabled = false;
        button.disabled = false;
        document.getElementById('avvio-invio').hidden = true;
    } catch (causa) {
        errore.textContent = causa.message;
    }
    void verificaDescrizione();
}
