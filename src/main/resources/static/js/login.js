/** Accesso: i profili dimostrativi compilano l'email e il pulsante segnala l'invio in corso. */
export function avviaLogin(form = document.getElementById('formLogin')) {
    if (!form) return;
    const email = document.getElementById('email');
    const password = document.getElementById('password');
    const button = document.getElementById('btnLogin');

    for (const profilo of document.querySelectorAll('.demo-pill-btn[data-email]')) {
        profilo.addEventListener('click', () => {
            email.value = profilo.dataset.email;
            password.focus();
        });
    }

    form.addEventListener('submit', () => {
        button.disabled = true;
        button.textContent = 'Accesso in corso…';
    });

    window.addEventListener('pageshow', () => {
        button.disabled = false;
        button.textContent = 'Accedi';
    });

    document.getElementById('esito-recupero')?.focus();
}
