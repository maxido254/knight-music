// "Install app" button for Android and Windows. It shows only when the browser says the page can be installed.
const button = document.createElement('button');
button.className = 'ghost';
button.textContent = 'Install app';
button.hidden = true;
document.querySelector('#acct').before(button);

let prompt = null;
addEventListener('beforeinstallprompt', (e) => {
  e.preventDefault();
  prompt = e;
  button.hidden = false;
});
button.addEventListener('click', async () => {
  if (!prompt) return;
  const p = prompt;
  prompt = null;
  button.hidden = true;
  await p.prompt();
});
addEventListener('appinstalled', () => { button.hidden = true; });
