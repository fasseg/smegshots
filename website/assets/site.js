// Copy buttons on code blocks and a lightbox for screenshots. No tracking, no external requests.
(function () {
  document.querySelectorAll('pre').forEach(function (pre) {
    if (pre.dataset.nocopy !== undefined) return;
    var b = document.createElement('button');
    b.className = 'copy'; b.type = 'button'; b.textContent = 'copy';
    b.addEventListener('click', function () {
      var text = Array.prototype.map.call(pre.querySelectorAll('code'), function (c) {
        return c.innerText.split('\n').map(function (l) { return l.replace(/^\$ /, ''); })
          .filter(function (l) { return !/^\s*#/.test(l); }).join('\n');
      }).join('\n').trim();
      navigator.clipboard.writeText(text).then(function () { b.textContent = 'copied'; setTimeout(function () { b.textContent = 'copy'; }, 1200); });
    });
    pre.appendChild(b);
  });

  var box = document.createElement('div');
  box.className = 'lightbox';
  box.innerHTML = '<img alt="">';
  document.body.appendChild(box);
  box.addEventListener('click', function () { box.classList.remove('open'); });
  document.addEventListener('keydown', function (e) { if (e.key === 'Escape') box.classList.remove('open'); });
  document.querySelectorAll('a.shot').forEach(function (a) {
    a.addEventListener('click', function (e) {
      e.preventDefault();
      var img = box.querySelector('img');
      img.src = a.getAttribute('href');
      img.alt = (a.querySelector('img') || {}).alt || '';
      box.classList.add('open');
    });
  });
})();
