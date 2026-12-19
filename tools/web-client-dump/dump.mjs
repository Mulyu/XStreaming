#!/usr/bin/env node
// Download the official xCloud / GeForce NOW web clients (HTML + every webpack
// chunk) for offline analysis. Output goes to ./out (git-ignored); nothing
// downloaded here may be committed.
//
// Usage: node tools/web-client-dump/dump.mjs [xcloud|xcloud-legacy|gfn|all] [--format] [--out DIR]
//
// Downloads go through curl so the usual HTTPS_PROXY / CA settings apply.
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const UA =
  "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36";

const SERVICES = {
  // New xCloud client (Vite / React Router, ES modules under /assets/). Chunks are
  // found by crawling import graph from the entry page.
  xcloud: {
    entry: ["https://play.xbox.com/ja-JP/play"],
    assetHosts: ["play.xbox.com"],
    crawl: true,
  },
  // Legacy xCloud client (webpack, "playxbox"), still served on www.xbox.com/play
  // for some visitors. Chunks come from the webpack chunk map in client.*.js.
  "xcloud-legacy": {
    entry: ["https://www.xbox.com/ja-JP/play"],
    assetHosts: ["assets.play.xbox.com"],
    runtime: /\/client\.[0-9a-f]+\.js$/,
    marker: "assets.play.xbox.com/playxbox", // served only to some requests (A/B); retried
  },
  gfn: {
    entry: ["https://play.geforcenow.com/mall/"],
    assetHosts: ["play.geforcenow.com"],
    runtime: /\/runtime\.[0-9a-f]+\.js$/,
  },
};

const args = process.argv.slice(2);
const target = args.find((a, i) => !a.startsWith("--") && args[i - 1] !== "--out") ?? "all";
const format = args.includes("--format");
const here = path.dirname(fileURLToPath(import.meta.url));
const outIdx = args.indexOf("--out");
const outRoot = outIdx >= 0 ? path.resolve(args[outIdx + 1]) : path.join(here, "out");

function fetchTo(url, file) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  const code = execFileSync("curl", ["-sSL", "-A", UA, "-o", file, "-w", "%{http_code}", url], { encoding: "utf8" });
  if (code !== "200") {
    fs.rmSync(file, { force: true });
    throw new Error(`${code} ${url}`);
  }
}

// Parses `X.u=e=>"prefix"+({id:"name"}[e]||e)+"."+{id:"hash"}[e]+".suffix"`
// (both shapes produced by webpack 5) and returns chunk paths relative to the
// public path.
function chunkPaths(runtimeSrc) {
  const m = runtimeSrc.match(
    /\.u=e=>(?:"([^"]*)"\+)?\(?(?:\(\{([^{}]*)\}\[e\]\|\|e\)\+)?"\."\+\{([^{}]*)\}\[e\]\+"([^"]+)"/,
  );
  if (!m) throw new Error("webpack chunk map not found in runtime");
  const [, prefix = "", namesSrc = "", hashesSrc, suffix] = m;
  const names = Object.fromEntries([...namesSrc.matchAll(/(\d+):"([^"]+)"/g)].map((x) => [x[1], x[2]]));
  return [...hashesSrc.matchAll(/(\d+):"([^"]+)"/g)].map(([, id, h]) => `${prefix}${names[id] ?? id}.${h}${suffix}`);
}

function publicPath(runtimeSrc, runtimeUrl) {
  const p = runtimeSrc.match(/\.p="([^"]*)"/)?.[1];
  return p ? new URL(p, runtimeUrl).href : new URL(".", runtimeUrl).href;
}

function dump(name, svc) {
  const dir = path.join(outRoot, name, new Date().toISOString().slice(0, 10));
  const raw = path.join(dir, "raw");
  console.log(`[${name}] -> ${dir}`);
  let entry;
  for (let attempt = 0; attempt < (svc.marker ? 12 : 1) && !entry; attempt++) {
    for (const u of svc.entry) {
      try {
        fetchTo(u, path.join(raw, "index.html"));
        if (svc.marker && !fs.readFileSync(path.join(raw, "index.html"), "utf8").includes(svc.marker)) continue;
        entry = u;
        break;
      } catch (e) {
        console.warn(`[${name}] ${e.message}`);
      }
    }
  }
  if (!entry) throw new Error(`[${name}] could not fetch any entry page`);
  const html = fs.readFileSync(path.join(raw, "index.html"), "utf8");
  const urls = [...html.matchAll(/<(?:script|link)[^>]+(?:src|href)="([^"]+\.(?:js|css)[^"]*)"/g)]
    .map((m) => new URL(m[1], entry).href)
    // First-party bundles only; third-party scripts (jQuery, consent, header) are skipped.
    .filter((u) => svc.assetHosts.includes(new URL(u).host));
  const files = new Map(); // url -> local path
  const local = (u) => path.join(raw, new URL(u).host, new URL(u).pathname);
  const failed = [];
  const tryFetch = (u) => {
    try {
      fetchTo(u, local(u));
      files.set(u, local(u));
    } catch (e) {
      failed.push(e.message);
    }
  };
  for (const u of new Set(urls)) tryFetch(u);

  if (svc.crawl) {
    // ES-module graph: follow static imports, dynamic import("...") and
    // modulepreload hints, starting from the entry HTML.
    // Also matches bare "/assets/x.js" strings, which covers window.__reactRouterManifest
    // (every route module and its imports) and Vite's __vite__mapDeps lists.
    const re = /(?:from\s*|import\s*\(?\s*|href=|(?=["'`]))["'`](\/?(?:\.\.?\/)?(?:assets\/)?[A-Za-z0-9._\/-]+\.(?:js|css))["'`]/g;
    const queue = [[html, entry]];
    for (const [u, f] of files) if (u.endsWith(".js")) queue.push([fs.readFileSync(f, "utf8"), u]);
    while (queue.length) {
      const [src, base] = queue.pop();
      for (const m of src.matchAll(re)) {
        let u;
        try { u = new URL(m[1], base).href; } catch { continue; }
        if (!svc.assetHosts.includes(new URL(u).host) || files.has(u) || failed.some((f) => f.endsWith(u))) continue;
        tryFetch(u);
        if (files.has(u) && u.endsWith(".js")) queue.push([fs.readFileSync(files.get(u), "utf8"), u]);
      }
    }
  }

  const runtimeUrl = svc.runtime && [...files.keys()].find((u) => svc.runtime.test(new URL(u).pathname));
  if (runtimeUrl) {
    const src = fs.readFileSync(files.get(runtimeUrl), "utf8");
    const base = publicPath(src, runtimeUrl);
    const chunks = chunkPaths(src).map((p) => new URL(p, base).href).filter((u) => !files.has(u));
    console.log(`[${name}] ${chunks.length} lazy chunks`);
    for (const u of chunks) tryFetch(u);
  } else if (!svc.crawl) console.warn(`[${name}] runtime not found; lazy chunks skipped`);

  fs.writeFileSync(
    path.join(dir, "manifest.json"),
    JSON.stringify({ entry, fetchedAt: new Date().toISOString(), files: [...files.keys()].sort(), failed }, null, 2),
  );
  console.log(`[${name}] ${files.size + 1} files, ${failed.length} failed`);

  if (format) {
    console.log(`[${name}] formatting with prettier...`);
    const pretty = path.join(dir, "pretty");
    fs.cpSync(raw, pretty, { recursive: true });
    execFileSync("npx", ["--yes", "prettier@3", "--write", "--log-level", "warn", "--no-config", "--ignore-path", "", pretty], {
      stdio: "inherit",
      cwd: here,
    });
  }
}

const names = target === "all" ? Object.keys(SERVICES) : [target];
for (const n of names) {
  if (!SERVICES[n]) throw new Error(`unknown service: ${n}`);
  dump(n, SERVICES[n]);
}
