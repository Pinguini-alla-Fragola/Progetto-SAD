/** Opzione di un menu a tendina. */
export function opzione(valore, testo) {
    const opt = document.createElement('option');
    opt.value = valore;
    opt.textContent = testo;
    return opt;
}

const chiaveOpzione = o => `${o.value}\u0000${o.textContent}`;
const nomeMisura = m => m.dati?.nome || m.nome || `Misura #${m.id}`;

/**
 * Misura a cui la OPT dichiara i conteggi. Se la misura scelta esce dal catalogo con valori già inseriti, la bozza
 * resta «orfana»: per passare a un'altra misura bisogna svuotare i conteggi o annullare il cambio.
 */
export class SceltaMisura {
    constructor({ form, select, voci, avviso, cambioBox, cambioTesto }) {
        Object.assign(this, { form, select, voci, avviso, cambioBox, cambioTesto });
        /** @type {Map<string, string>} id → nome delle misure attive */
        this.attive = new Map();
        this.catalogoCaricato = false;
        this.selezionataId = '';
        this.selezionataNome = '';
        /** @type {{misuraId: string, misuraNome: string} | null} misura a cui appartengono i valori in bozza */
        this.bozzaOrfana = null;
        /** @type {{misuraId: string, misuraNome: string} | null} misura scelta in attesa di conferma */
        this.transizione = null;
        this.erroreCatalogo = false;
    }

    haValoriBozza() {
        if (!this.voci?.querySelectorAll) return false;
        return Array.from(this.voci.querySelectorAll('input[name="valore"]'))
            .some(input => String(input.value ?? '').trim() !== '');
    }

    sincronizzaValore(valore) {
        if (!this.select) return;
        this.select.value = valore;
        if (this.form?.elements?.misuraId && this.form.elements.misuraId !== this.select) {
            this.form.elements.misuraId.value = valore;
        }
    }

    /** Sostituisce le opzioni solo se cambiano, così la scelta e il focus restano dove sono. */
    applicaOpzioni(opzioni, valoreSelezionato) {
        if (!this.select) return;
        const correnti = Array.from(this.select.options || [], chiaveOpzione);
        const nuove = opzioni.map(chiaveOpzione);
        const identiche = correnti.length === nuove.length && correnti.every((v, i) => v === nuove[i]);
        if (!identiche) this.select.replaceChildren(...opzioni);
        if (String(this.select.value ?? '') !== valoreSelezionato || !identiche) this.sincronizzaValore(valoreSelezionato);
    }

    opzioniConVuota(attive = [...this.attive].map(([id, nome]) => ({ id, nome }))) {
        return [opzione('', 'Seleziona una misura'), ...attive.map(({ id, nome }) => opzione(id, nome))];
    }

    messaggi() {
        const messaggi = [];
        if (this.bozzaOrfana) {
            messaggi.push(`La misura precedente («${this.bozzaOrfana.misuraNome}») non è più disponibile: i conteggi in bozza appartengono a tale misura. Seleziona una misura attiva e conferma lo svuotamento prima di salvare.`);
        } else if (this.catalogoCaricato && this.attive.size === 0) {
            messaggi.push('Nessuna misura attiva disponibile nel catalogo: il salvataggio è bloccato.');
        } else if (this.selezionataId === '' && this.catalogoCaricato && this.attive.size > 0) {
            messaggi.push('La misura selezionata non è più disponibile. Seleziona una misura attiva per continuare.');
        }
        if (this.erroreCatalogo) messaggi.push("Impossibile aggiornare il catalogo misure: mantenuto l'ultimo elenco valido.");
        return messaggi.join(' ');
    }

    /** Avviso sotto il menu e, con una bozza orfana, la richiesta di conferma del cambio di misura. */
    aggiornaStato() {
        const testoAvviso = this.messaggi();
        if (this.avviso) {
            this.avviso.textContent = testoAvviso;
            this.avviso.hidden = testoAvviso.length === 0;
        } else if (testoAvviso && this.form?.querySelector) {
            const esitoFallback = this.form.querySelector('.picus-esito');
            if (esitoFallback) esitoFallback.textContent = testoAvviso;
        }
        if (!this.cambioBox) return;
        const mostraConferma = Boolean(this.bozzaOrfana && this.transizione && this.haValoriBozza());
        this.cambioBox.hidden = !mostraConferma;
        if (this.cambioTesto) {
            this.cambioTesto.textContent = mostraConferma
                ? `I conteggi inseriti si riferiscono a «${this.bozzaOrfana.misuraNome}». Passando a «${this.transizione.misuraNome}», i soli campi conteggio verranno svuotati (anno e trimestre restano invariati).`
                : '';
        }
    }

    segnalaErroreCatalogo() {
        this.erroreCatalogo = true;
        this.aggiornaStato();
    }

    seleziona(id, nome) {
        this.selezionataId = id;
        this.selezionataNome = nome;
    }

    /** Con valori già inseriti, la misura precedente diventa la proprietaria della bozza. */
    rendiOrfana(precedente, nomePrecedente) {
        if (precedente && !this.bozzaOrfana && this.haValoriBozza()) {
            this.bozzaOrfana = { misuraId: precedente, misuraNome: nomePrecedente };
        }
    }

    /** Aggiorna il menu con un nuovo elenco del catalogo, conservando la scelta se la misura è ancora attiva. */
    aggiorna(misure) {
        if (!this.select || !Array.isArray(misure)) return;
        const precedentiMisure = new Map(this.attive);
        const attive = misure.filter(m => m.attiva !== false).map(m => ({ id: String(m.id), nome: nomeMisura(m) }));
        this.attive = new Map(attive.map(({ id, nome }) => [id, nome]));
        const catalogoEraCaricato = this.catalogoCaricato;
        this.catalogoCaricato = true;
        this.erroreCatalogo = false;

        const opzioniPrima = Array.from(this.select.options || []);
        const valorePrima = String(this.select.value ?? '');
        const precedente = valorePrima.trim();
        const nomePrecedente = precedentiMisure.get(precedente)
            || (this.selezionataId === precedente ? this.selezionataNome : '')
            || opzioniPrima.find(o => String(o.value ?? '') === valorePrima)?.textContent
            || `Misura #${precedente}`;

        if (attive.length === 0) {
            this.rendiOrfana(precedente, nomePrecedente);
            this.transizione = null;
            this.seleziona('', '');
            this.applicaOpzioni([opzione('', 'Nessuna misura attiva disponibile')], '');
        } else if (precedente && this.attive.has(precedente)) {
            const vuota = this.bozzaOrfana ? [opzione('', 'Seleziona una misura')] : [];
            this.applicaOpzioni([...vuota, ...attive.map(({ id, nome }) => opzione(id, nome))], precedente);
            this.seleziona(precedente, this.attive.get(precedente) || '');
            if (this.transizione?.misuraId === precedente) this.transizione = { misuraId: precedente, misuraNome: this.selezionataNome };
        } else if (precedente) {
            if (this.transizione?.misuraId === precedente) this.transizione = null;
            else this.rendiOrfana(precedente, nomePrecedente);
            this.seleziona('', '');
            this.applicaOpzioni(this.opzioniConVuota(attive), '');
        } else if (!catalogoEraCaricato && opzioniPrima.length === 0 && !this.bozzaOrfana && !this.haValoriBozza()) {
            // Primo popolamento: si propone la prima misura attiva.
            this.applicaOpzioni(attive.map(({ id, nome }) => opzione(id, nome)), attive[0].id);
            this.seleziona(attive[0].id, attive[0].nome);
        } else {
            this.seleziona('', '');
            this.applicaOpzioni(this.opzioniConVuota(attive), '');
        }
        this.aggiornaStato();
    }

    rimuoviOpzioneVuotaSeValida(valore) {
        if (!this.select || !valore) return;
        const attive = Array.from(this.select.options || [])
            .filter(o => String(o.value ?? '') !== '')
            .map(o => opzione(String(o.value), o.textContent));
        if (attive.some(o => o.value === valore)) this.applicaOpzioni(attive, valore);
    }

    /** Scelta dal menu: con una bozza orfana il cambio resta in attesa di conferma. */
    cambia() {
        const nuovaId = String(this.select.value ?? '').trim();
        if (!nuovaId) {
            this.transizione = null;
            this.seleziona('', '');
            this.aggiornaStato();
            return;
        }
        const nomeNuova = this.attive.get(nuovaId) || `Misura #${nuovaId}`;
        if (this.bozzaOrfana && this.haValoriBozza()) {
            this.transizione = { misuraId: nuovaId, misuraNome: nomeNuova };
            this.aggiornaStato();
            return;
        }
        this.bozzaOrfana = null;
        this.transizione = null;
        this.seleziona(nuovaId, nomeNuova);
        this.rimuoviOpzioneVuotaSeValida(nuovaId);
        this.aggiornaStato();
    }

    /** Conferma del cambio: si svuotano i soli conteggi e si passa alla misura scelta. */
    svuotaBozza() {
        if (!this.transizione && !this.bozzaOrfana) return;
        const targetId = this.transizione?.misuraId || String(this.select?.value ?? '').trim();
        if (!targetId || !this.attive.has(targetId)) {
            this.transizione = null;
            this.sincronizzaValore('');
            this.aggiornaStato();
            return;
        }
        for (const input of this.voci?.querySelectorAll?.('input[name="valore"]') ?? []) input.value = '';
        this.bozzaOrfana = null;
        this.transizione = null;
        this.seleziona(targetId, this.attive.get(targetId) || '');
        this.rimuoviOpzioneVuotaSeValida(targetId);
        this.aggiornaStato();
        if (this.avviso) {
            this.avviso.textContent = `Conteggi in bozza svuotati. Ora puoi compilare per «${this.selezionataNome}».`;
            this.avviso.hidden = false;
        }
        this.voci?.querySelector?.('input[name="valore"]')?.focus?.();
    }

    /** Fissa la misura di una correzione (#420): i valori nel modulo sono quelli inviati per questa misura. */
    imposta(id) {
        this.bozzaOrfana = null;
        this.transizione = null;
        this.sincronizzaValore(id);
        this.seleziona(id, this.attive.get(id) || `Misura #${id}`);
        this.rimuoviOpzioneVuotaSeValida(id);
        this.aggiornaStato();
    }

    annullaCambio() {
        this.transizione = null;
        this.seleziona('', '');
        this.applicaOpzioni(this.opzioniConVuota(), '');
        this.aggiornaStato();
        this.select?.focus?.();
    }

    collega({ svuota, annulla }) {
        this.select?.addEventListener?.('change', () => this.cambia());
        svuota?.addEventListener?.('click', () => this.svuotaBozza());
        annulla?.addEventListener?.('click', () => this.annullaCambio());
    }
}
