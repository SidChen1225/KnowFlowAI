import fs from 'node:fs';
const API = 'http://localhost:8080/api/v1';
const suffix = Math.random().toString(36).slice(2, 8);
const ownerEmail = `p71close_owner_${suffix}@example.com`;
const adminEmail = `p71close_admin_${suffix}@example.com`;
async function post(path, body, token, tenant) {
  const response = await fetch(API + path, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(tenant ? { 'X-Tenant-Id': String(tenant) } : {}),
    },
    body: JSON.stringify(body),
  });
  const json = await response.json();
  if (!response.ok) throw new Error(`${path} ${response.status} ${JSON.stringify(json)}`);
  return json.data;
}
const owner = await post('/auth/register', {
  username: `p71close_owner_${suffix}`,
  email: ownerEmail,
  password: 'Test123456',
  companyName: 'P71 Closure Tenant',
  displayName: 'P71 Owner',
});
const admin = await post('/auth/register', {
  username: `p71close_admin_${suffix}`,
  email: adminEmail,
  password: 'Test123456',
  companyName: 'P71 Admin Own Tenant',
  displayName: 'P71 Admin',
});
const tenant = owner.workspaces[0].id;
const invite = await post('/tenants/members/invitations', {
  email: adminEmail,
  role: 'ADMIN',
}, owner.accessToken, tenant);
await post('/tenants/members/invitations/accept', {
  token: invite.invitationToken,
}, admin.accessToken);
const key = await post('/settings/api-keys', {
  name: 'P71 Expiring Key',
  expiresAt: new Date(Date.now() + 7 * 86400000).toISOString(),
}, owner.accessToken, tenant);
fs.writeFileSync('target/p71-close-seed.json', JSON.stringify({
  tenant,
  ownerEmail,
  adminEmail,
  keyId: key.id,
  keySecret: key.secret,
  keyExpiresAt: key.expiresAt,
}, null, 2));
console.log(JSON.stringify({ tenant, ownerEmail, adminEmail, keyId: key.id, expiresAt: key.expiresAt }));
