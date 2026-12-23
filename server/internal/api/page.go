package api

import (
	"html/template"

	"relay/internal/store"
)

// Scheme is the link scheme the Android app listens to. The release build sets
// it together with the product name (-ldflags -X), so the name lives in one place.
var Scheme = "relayapp"

// The page behind every invitation link. The secret part of an invitation is in
// the URL fragment, which browsers never send to the server.
var pageT = template.Must(template.New("p").Parse(`<!doctype html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>{{.Name}}</title>
<style nonce="{{.Nonce}}">:root{color-scheme:light dark}body{font:17px/1.5 system-ui,sans-serif;max-width:30rem;margin:18vh auto;padding:0 1.5rem}
a{display:inline-block;margin-top:1rem;padding:.8rem 1.4rem;border-radius:.9rem;border:2px solid;color:inherit;text-decoration:none;font-weight:600}
[hidden]{display:none}</style>
<h1>{{.Name}}</h1><p id="i" hidden>You have an invitation. Open it on the phone where the app is installed.</p>
<p id="n">This private server is running. Open an invitation link to join it.</p><a id="a" hidden>Open invitation</a>
<script nonce="{{.Nonce}}">var h=location.hash.slice(1);if(/^[A-Za-z0-9_=&%.:~-]+$/.test(h)){var a=document.getElementById('a');
a.href={{.Scheme}}+'://join?'+h;a.hidden=false;document.getElementById('i').hidden=false;document.getElementById('n').hidden=true}</script></html>`))

func (s *Server) page(r *request) error {
	nonce := store.RandomID(16)
	h := r.w.Header()
	h.Set("Content-Type", "text/html; charset=utf-8")
	h.Set("Content-Security-Policy", "default-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'; style-src 'nonce-"+nonce+"'; script-src 'nonce-"+nonce+"'")
	return pageT.Execute(r.w, map[string]string{"Name": s.cfg.Name, "Nonce": nonce, "Scheme": Scheme})
}
