import { api } from './area-client.js';
import { LetturaRecente, annullata } from './lettura-recente.js';
import { registraErrore } from './registro-errori.js';
import { messaggioErrore } from './esiti-form.js';
import { avviaAttesa } from './attesa-pulsante.js';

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
 * I riferimenti degli invii salvati nella memoria della scheda, per utente. Conserva solo chiave e impronta: la
 * descrizione non viene salvata nel browser.
 */
class MemoriaInvii {
    #chiave;
    // Presente finché l'utente non conferma di aver controllato le richieste dopo un riferimento alterato.
    #chiaveVerifica;
    // Riferimento alterato visto da questa pagina, anche se la scheda non ha potuto annotarlo.
    #daVerificare = false;

    constructor(utente) {
        this.#chiave = 'picus:invio-pendente:' + utente;
        this.#chiaveVerifica = 'picus:invio-da-verificare:' + utente;
    }

    /**
     * I riferimenti validi salvati nella scheda. Se il valore è stato alterato (non è JSON o non ha la forma attesa)
     * restano quelli validi, e si annota che serve una verifica: l'invio di cui si è perso il riferimento potrebbe
     * essere già registrato, quindi una chiave nuova parte solo dopo «Ho verificato».
     */
    leggi() {
        const testo = sessionStorage.getItem(this.#chiave);
        const salvati = leggiJson(testo);
        const oggetto = salvati !== null && typeof salvati === 'object';
        // Le pagine aperte prima dell’aggiornamento salvavano un singolo riferimento.
        const elenco = Array.isArray(salvati) ? salvati : oggetto ? [{ ...salvati, attivo: true }] : [];
        const riferimenti = elenco.filter(riferimentoValido);
        if ((testo !== null && !oggetto) || riferimenti.length !== elenco.length) this.#annotaVerifica(riferimenti);
        return riferimenti;
    }

    salva(riferimenti) {
        if (riferimenti.length) sessionStorage.setItem(this.#chiave, JSON.stringify(riferimenti));
        else sessionStorage.removeItem(this.#chiave);
    }

    get daVerificare() {
        return this.#daVerificare || sessionStorage.getItem(this.#chiaveVerifica) !== null;
    }

    /** «Ho verificato»: i riferimenti restano per ripetere gli invii già fatti, nessuno è più quello in corso. */
    verificata() {
        this.salva(this.leggi().map(rif => ({ ...rif, attivo: false })));
        sessionStorage.removeItem(this.#chiaveVerifica);
        this.#daVerificare = false;
    }

    #annotaVerifica(riferimenti) {
        this.#daVerificare = true;
        try {
            // Prima l'annotazione: se non si può scrivere, il valore alterato resta e si riconosce al prossimo avvio.
            sessionStorage.setItem(this.#chiaveVerifica, '1');
            this.salva(riferimenti);
        } catch (causa) {
            registraErrore('Verifica dell’invio non annotata nella memoria della scheda', causa);
        }
    }
}

function leggiJson(testo) {
    try {
        return JSON.parse(testo);
    } catch (causa) {
        registraErrore('Riferimento di invio non leggibile nella memoria della scheda', causa);
        return null;
    }
}

async function improntaDi(dati) {
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(JSON.stringify(dati)));
    return [...new Uint8Array(digest)].map(byte => byte.toString(16).padStart(2, '0')).join('');
}

/** Il conteggio delle persone, che vale solo per un nucleo. Stessa regola e stesso testo del server. */
class CampoNucleo {
    constructor(form) {
        this.form = form;
        this.contenitore = document.getElementById('campo-persone-nucleo');
        this.campo = form.elements.namedItem('personeNucleo');
    }

    get valore() {
        return this.campo?.value ?? '';
    }

    // Per una persona il campo sparisce e, disattivato, non blocca la validazione.
    mostra() {
        const nucleo = this.form.elements.tipoDestinatario.value === 'NUCLEO';
        this.contenitore.hidden = !nucleo;
        if (this.campo) this.campo.disabled = !nucleo;
    }

    // Un valore non intero o minore di 1 non parte.
    get nonValido() {
        const campo = this.campo;
        if (!campo || campo.disabled) return false;
        if (campo.validity?.badInput) return true;
        if (campo.value === '') return false;
        const numero = Number(campo.value);
        return !Number.isInteger(numero) || numero < 1 || numero > MASSIMO_INTERO;
    }

    segnala() {
        document.getElementById('errore-personeNucleo').textContent = ERRORE_NUCLEO;
        this.campo.setAttribute('aria-invalid', 'true');
    }

    collega() {
        this.form.addEventListener('change', event => {
            if (event.target.name === 'tipoDestinatario') this.mostra();
        });
        this.form.addEventListener('reset', () => queueMicrotask(() => this.mostra()));
        this.mostra();
        this.campo?.addEventListener('input', () => {
            this.campo.removeAttribute('aria-invalid');
            document.getElementById('errore-personeNucleo').textContent = '';
        });
        // La validazione del browser ferma l'invio prima del gestore: il testo accanto al campo resta quello del server.
        this.campo?.addEventListener('invalid', () => { if (this.nonValido) this.segnala(); });
    }
}

/**
 * Modulo della nuova richiesta. Un invio senza risposta si ripete con lo stesso riferimento, che resta nella memoria
 * della scheda, così il server non registra due volte la stessa richiesta.
 */
class NuovaRichiesta {
    // Vale l'ultima verifica della descrizione: le risposte arrivate tardi da verifiche superate si scartano.
    #verifiche = new LetturaRecente();
    #invio;
    #occupato = false;
    #sessioneDaRicaricare = false;

    constructor(form) {
        this.form = form;
        this.campi = document.getElementById('campi-invio');
        this.button = document.getElementById('btnInvia');
        this.errore = document.getElementById('errore-invio');
        this.incerto = document.getElementById('invio-incerto');
        this.nuovo = document.getElementById('nuovo-invio');
        this.precedenti = document.getElementById('invii-precedenti');
        this.descrizione = form.elements.description;
        this.avvisoDescrizione = document.getElementById('descrizione-sospesa');
        this.nucleo = new CampoNucleo(form);
        this.memoria = new MemoriaInvii(form.dataset.utente);
        // Il token renderizzato appartiene alla sessione che ha aperto il modulo.
        this.csrf = {
            headerName: form.dataset.csrfHeader,
            token: form.elements.namedItem(form.dataset.csrfParametro)?.value
        };
    }

    collega() {
        this.nucleo.collega();
        this.nuovo.addEventListener('click', () => this.iniziaNuova());
        this.form.addEventListener('submit', event => this.invia(event));
        this.#avvia();
        void this.verificaDescrizione();
    }

    /**
     * Con l'oscuramento attivo e il servizio che lo esegue fermo il server non accetta descrizioni: il campo si chiude
     * con un avviso e la richiesta si invia senza. Se la verifica non risponde il campo resta aperto, perché il server
     * rifiuta comunque una descrizione che non può oscurare.
     */
    async verificaDescrizione() {
        const url = this.form.dataset.verificaDescrizione;
        if (!url) return;
        const lettura = this.#verifiche.avvia();
        try {
            // Con un segnale api() non condivide la lettura: dopo un rifiuto serve una risposta nuova, non quella
            // della verifica ancora in corso partita prima dell'invio.
            const { descrizioneCompilabile } = await api(url, {
                headers: { 'Cache-Control': 'no-cache' }, signal: lettura.signal
            });
            if (!lettura.attuale()) return;
            this.descrizione.disabled = descrizioneCompilabile === false;
            this.avvisoDescrizione.textContent = this.descrizione.disabled ? DESCRIZIONE_SOSPESA : '';
        } catch (causa) {
            if (!annullata(causa)) registraErrore('Verifica della descrizione non riuscita', causa);
        } finally {
            this.#verifiche.conclusa(lettura);
        }
    }

    get #fermo() {
        return this.#occupato || this.#sessioneDaRicaricare;
    }

    iniziaNuova() {
        if (this.#fermo) return;
        try {
            this.memoria.verificata();
        } catch {
            this.errore.textContent = 'Impossibile conservare il riferimento. Ricarica la pagina prima di iniziare una nuova richiesta.';
            return;
        }
        this.#invio = undefined;
        this.form.reset();
        this.errore.textContent = '';
        this.incerto.hidden = true;
        this.precedenti.hidden = false;
        this.campi.disabled = false;
        this.button.textContent = 'Invia richiesta';
        this.form.elements.misuraId.focus();
    }

    async invia(event) {
        event.preventDefault();
        if (this.#fermo) return;
        if (this.nucleo.nonValido) {
            this.nucleo.segnala();
            this.nucleo.campo.focus();
            return;
        }
        this.#occupa(true);
        try {
            if (await this.#preparato()) await this.#registra();
        } finally {
            this.#occupa(false);
        }
    }

    #occupa(occupato) {
        this.#occupato = occupato;
        const bloccati = occupato || this.#sessioneDaRicaricare;
        this.button.disabled = bloccati;
        this.nuovo.disabled = bloccati;
    }

    /** Il riferimento dell'invio, nuovo o quello di un tentativo precedente; false se l'invio non può partire. */
    async #preparato() {
        try {
            this.#invio ??= await this.#preparaInvio();
            return true;
        } catch (causa) {
            const daVerificare = causa instanceof InvioDaVerificare;
            this.errore.textContent = daVerificare ? causa.message
                : causa.message + ' Se la memoria del browser è disabilitata, abilitala per proteggere l’invio dai duplicati.';
            // Il messaggio rimanda a «Ho verificato, inizia una nuova richiesta»: il pulsante deve essere in vista.
            if (daVerificare) this.incerto.hidden = false;
            return false;
        }
    }

    #datiDelModulo() {
        const elementi = this.form.elements;
        const dati = {
            misuraId: Number(elementi.misuraId.value),
            tipoDestinatario: elementi.tipoDestinatario.value,
            comuneCodice: elementi.comuneCodice.value,
            // Con il campo chiuso per un disservizio la richiesta parte senza descrizione.
            description: this.descrizione.disabled ? null : this.descrizione.value.trim() || null
        };
        // La chiave si omette per una persona o se il campo è vuoto: il server rifiuta un conteggio fuori dal nucleo.
        const persone = this.nucleo.valore;
        if (dati.tipoDestinatario === 'NUCLEO' && persone !== '') dati.personeNucleo = Number(persone);
        return dati;
    }

    async #preparaInvio() {
        const dati = this.#datiDelModulo();
        const impronta = await improntaDi(dati);
        const riferimenti = this.memoria.leggi();
        const attivo = riferimenti.find(rif => rif.attivo);
        if (attivo && attivo.impronta !== impronta) {
            throw new InvioDaVerificare('C’è un invio da verificare. Reinserisci gli stessi dati o scegli «Ho verificato, inizia una nuova richiesta».');
        }
        const precedente = attivo ?? riferimenti.find(rif => rif.impronta === impronta);
        // Ripetere un invio con il suo riferimento è sicuro; una chiave nuova aspetta la verifica.
        if (!precedente && this.memoria.daVerificare) throw new InvioDaVerificare(RIFERIMENTO_ALTERATO);
        const chiave = precedente?.chiave || crypto.randomUUID();
        const altri = riferimenti.filter(rif => rif.chiave !== chiave);
        this.memoria.salva([...altri, { chiave, impronta, attivo: true }]);
        return { chiave, dati, incerto: !!precedente, altri };
    }

    async #registra() {
        this.errore.textContent = '';
        for (const nodo of this.form.querySelectorAll('[aria-invalid]')) nodo.removeAttribute('aria-invalid');
        for (const nodo of this.form.querySelectorAll('.picus-errore')) nodo.textContent = '';
        this.campi.disabled = true;
        const fineAttesa = avviaAttesa(this.button);
        try {
            const richiesta = await api('/api/richieste', {
                method: 'POST', body: this.#invio.dati, headers: { 'Idempotency-Key': this.#invio.chiave }, csrf: this.csrf
            });
            this.memoria.salva(this.#invio.altri);
            this.#mostraConferma(richiesta);
        } catch (causa) {
            fineAttesa();
            this.#invioNonRiuscito(causa);
        }
    }

    #mostraConferma(richiesta) {
        const elementi = this.form.elements;
        this.form.hidden = true;
        document.getElementById('invio-intestazione').hidden = true;
        document.getElementById('conferma-misura').textContent = elementi.misuraId.selectedOptions[0].textContent;
        document.getElementById('conferma-comune').textContent = elementi.comuneCodice.selectedOptions[0].textContent;
        document.getElementById('linkDettaglio').href = '/richieste/' + encodeURIComponent(richiesta.id);
        const conferma = document.getElementById('conferma');
        conferma.hidden = false;
        conferma.focus();
    }

    #invioNonRiuscito(causa) {
        this.errore.textContent = messaggioErrore(causa,
            { rete: 'Riprova per verificare l’invio senza creare duplicati.' });
        this.#sessioneDaRicaricare = [401, 403].includes(causa.stato);
        if (this.#sessioneDaRicaricare) {
            this.errore.textContent = 'La sessione potrebbe essere cambiata. Ricarica la pagina o accedi di nuovo prima di inviare.';
        }
        if (this.#nonRegistrata(causa)) this.#scartaInvio();
        else {
            this.#invio.incerto = true;
            this.incerto.hidden = false;
        }
        this.#mostraErroriCampi(causa.campi);
        this.button.textContent = this.#invio ? 'Riprova lo stesso invio' : 'Invia richiesta';
    }

    /**
     * Il backend restituisce un precedente invio prima dei controlli di catalogo: un 400 con gli stessi dati certifica
     * quindi che non è stato registrato. Un 503 con il codice concordato col back-end dice lo stesso: il controllo della
     * descrizione non ha risposto e la richiesta non è stata creata, quindi il modulo resta compilato e modificabile.
     * Ogni altro 503 può arrivare anche dopo il salvataggio: la chiave si conserva e il nuovo tentativo verifica lo
     * stesso invio.
     */
    #nonRegistrata(causa) {
        const descrizioneRifiutata = causa.stato === 503 && causa.codice === RICHIESTA_NON_REGISTRATA;
        // Il servizio di oscuramento può essersi fermato dopo l'apertura del modulo: si controlla di nuovo il campo.
        if (descrizioneRifiutata) void this.verificaDescrizione();
        if (causa.stato === 400 || descrizioneRifiutata) return true;
        return !this.#invio.incerto && [401, 403, 429].includes(causa.stato);
    }

    #scartaInvio() {
        this.memoria.salva(this.#invio.altri);
        this.precedenti.hidden = this.#invio.altri.length === 0;
        this.#invio = undefined;
        this.campi.disabled = this.#sessioneDaRicaricare;
        // Un riferimento alterato aspetta ancora la verifica: «Ho verificato» resta disponibile.
        this.incerto.hidden = !this.memoria.daVerificare;
    }

    // Un errore che non appartiene a un campo del modulo (per esempio un dato non ammesso) va nel messaggio generale.
    #mostraErroriCampi(campi = {}) {
        const senzaCampo = [];
        for (const [nome, testo] of Object.entries(campi)) {
            const messaggio = document.getElementById('errore-' + nome);
            if (messaggio) messaggio.textContent = testo;
            else senzaCampo.push(testo);
            this.form.querySelector('[name="' + CSS.escape(nome) + '"]')?.setAttribute('aria-invalid', 'true');
        }
        if (senzaCampo.length) this.errore.textContent = [this.errore.textContent, ...senzaCampo].join(' ');
        this.form.querySelector('[aria-invalid]')?.focus();
    }

    #avvia() {
        try {
            if (!this.form.dataset.utente || !this.csrf.headerName || !this.csrf.token) {
                throw new Error('Sessione non disponibile. Ricarica la pagina o accedi di nuovo.');
            }
            const riferimenti = this.memoria.leggi();
            if (riferimenti.some(rif => rif.attivo)) {
                this.incerto.hidden = false;
                this.button.textContent = 'Verifica lo stesso invio';
            }
            if (this.memoria.daVerificare) {
                this.incerto.hidden = false;
                this.errore.textContent = RIFERIMENTO_ALTERATO;
            }
            this.precedenti.hidden = !riferimenti.some(rif => !rif.attivo);
            this.campi.disabled = false;
            this.button.disabled = false;
            document.getElementById('avvio-invio').hidden = true;
        } catch (causa) {
            this.errore.textContent = causa.message;
        }
    }
}

/** Collega il modulo della nuova richiesta, se la pagina lo contiene. */
export function avviaNuovaRichiesta(form = document.getElementById('richiestaForm')) {
    if (form) new NuovaRichiesta(form).collega();
}
