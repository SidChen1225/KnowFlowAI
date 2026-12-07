import fs from 'node:fs';
const suffix = Math.random().toString(36).slice(2, 8);
const email = `p73owner_${suffix}@example.com`;
const response = await fetch('http://localhost:8080/api/v1/auth/register', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({
    username: `p73owner_${suffix}`,
    email,
    password: 'Test123456',
    companyName: 'P73 LLM Tenant',
    displayName: 'P73 Owner',
  }),
});
const json = await response.json();
if (!response.ok) throw new Error(JSON.stringify(json));
const owner = json.data;
fs.writeFileSync('target/p73-seed.json', JSON.stringify({
  email,
  tenant: owner.workspaces[0].id,
  token: owner.accessToken,
}, null, 2));
console.log(JSON.stringify({ email, tenant: owner.workspaces[0].id }));
