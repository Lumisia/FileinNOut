import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../../', import.meta.url))
// Simulate only obsolete public settings. Never render real private values here.
const oldSettings = `
backend:
  env:
    APP_FRONTEND_URL: https://old.example
    APP_BACKEND_URL: https://old-api.example/api
    APP_COOKIE_DOMAIN: old.example
ingress:
  hosts:
    frontend: old.example
    api: old-api.example
    swagger: old-swagger.example
`

function helmTemplate(args) {
  return execFileSync('helm', [
    'template', 'fileinnout', 'cicd/helm', '-n', 'fileinnout',
    '-f', 'cicd/helm/values-oci-k3s.yaml', '-f', '-', ...args,
  ], { cwd: root, input: oldSettings, encoding: 'utf8' }).replaceAll('\r\n', '\n')
}

function render(template) {
  return helmTemplate(['-f', 'cicd/helm/values-lumisia.yaml', '-s', `templates/${template}.yaml`])
}

function ingresses(manifest) {
  return manifest.split(/^---$/m)
    .filter((doc) => /^kind: Ingress$/m.test(doc))
    .map((doc) => ({
      name: doc.match(/^  name: (\S+)$/m)[1],
      hosts: [...doc.matchAll(/- host: "([^"]+)"/g)].map((m) => m[1]),
    }))
}

test('only the project API prefix belongs to FileinNOut on the shared host', () => {
  const ingress = render('lumisia-ingress')
  const shared = ingress.split('- host: "api.lumisia.dev"')[1].split('- host:')[0]
  assert.deepEqual([...shared.matchAll(/- path: (\S+)/g)].map(m => m[1]), ['/fileinnout/api'])
  assert.match(shared, /pathType: Prefix/)
  assert.doesNotMatch(ingress, /rewrite-target|use-regex/)
  assert.match(ingress, /secretName: "lumisia-origin-tls"/)
  assert.match(ingress, /path: \/wss[\s\S]*?-websocket/)
  assert.match(ingress, /host: "swagger\.lumisia\.dev"[\s\S]*?path: \/api\/v3\/api-docs/)
})

test('lumisia routing turns off the Ingresses for the old per-app hosts', () => {
  const routed = ingresses(helmTemplate(['-f', 'cicd/helm/values-lumisia.yaml']))
  assert.deepEqual(routed.map((item) => item.name), ['fileinnout-wafflebear-lumisia'])
  assert.deepEqual(routed[0].hosts, ['fileinnout.lumisia.dev', 'api.lumisia.dev', 'swagger.lumisia.dev'])

  // Without the lumisia overlay the chart keeps its old behavior.
  const legacy = ingresses(helmTemplate([]))
  assert.deepEqual(legacy.map((item) => item.name).sort(), [
    'fileinnout-wafflebear', 'fileinnout-wafflebear-api-redirect', 'fileinnout-wafflebear-swagger-redirect',
  ])
  assert.ok(legacy.find((item) => item.name === 'fileinnout-wafflebear').hosts.includes('old-api.example'))
})

test('both deployers apply public URL and cookie settings after private values', () => {
  for (const [file, privateFile] of [
    ['Jenkinsfile', '"$HELM_VALUES_PRIVATE"'],
    ['.github/workflows/main.yml', 'cicd/helm/values.private.ci.yaml'],
  ]) {
    const deployment = readFileSync(new URL(`../../${file}`, import.meta.url), 'utf8')
    const privateIndex = deployment.indexOf(`-f ${privateFile}`)
    assert.ok(privateIndex >= 0)
    assert.ok(deployment.indexOf('-f cicd/helm/values-lumisia.yaml') > privateIndex)
  }
  const env = render('backend-configmap')
  assert.match(env, /APP_FRONTEND_URL: "https:\/\/fileinnout\.lumisia\.dev"/)
  assert.match(env, /APP_BACKEND_URL: "https:\/\/api\.lumisia\.dev\/fileinnout\/api"/)
  assert.match(env, /APP_COOKIE_DOMAIN: ""/)
  assert.match(env, /APP_SECURE_COOKIE: "true"/)
  // The old hosts no longer resolve, so they must not stay trusted CORS origins.
  assert.match(env, /APP_EXTRA_CORS_ORIGINS: "https:\/\/swagger\.lumisia\.dev"\n/)
})

test('the frontend publishes the API base and the proxy preserves the Spring context and cookie scope', () => {
  const nginx = render('frontend-configmap')
  assert.match(nginx, /FILEINNOUT_API_BASE_URL = "https:\/\/api\.lumisia\.dev\/fileinnout\/api"/)
  assert.match(nginx, /if \(\$host = old\.example\) \{\s*return 302 https:\/\/fileinnout\.lumisia\.dev\$request_uri;/)
  assert.ok(nginx.includes('proxy_cookie_path ~^/api(/.*)?$ /fileinnout/api$1;'))
  assert.ok(nginx.includes('proxy_cookie_path ~^/$ /fileinnout/api;'))
  assert.match(nginx, /proxy_set_header X-Forwarded-Prefix \/fileinnout\/api;/)
  assert.match(nginx, /location \/fileinnout\/api\/ \{\s*proxy_pass http:\/\/fileinnout-wafflebear-backend:8080\/api\/;/)
  assert.match(nginx, /\(sse\|ws-stomp\)[\s\S]*?proxy_pass http:\/\/fileinnout-wafflebear-websocket:1234;/)
})
