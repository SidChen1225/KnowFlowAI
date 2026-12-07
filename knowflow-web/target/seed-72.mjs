import fs from 'node:fs';
const API = 'http://localhost:8080/api/v1';
const suffix = Math.random().toString(36).slice(2, 8);
const ownerEmail = `p72owner_${suffix}@example.com`;
const memberEmail = `p72member_${suffix}@example.com`;
async function request(path, method, body, token, tenant) {
  const response = await fetch(API + path, {
    method,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(tenant ? { 'X-Tenant-Id': String(tenant) } : {}),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const json = await response.json();
  if (!response.ok) throw new Error(`${method} ${path} ${response.status} ${JSON.stringify(json)}`);
  return json.data;
}
const owner = await request('/auth/register', 'POST', {
  username: `p72owner_${suffix}`,
  email: ownerEmail,
  password: 'Test123456',
  companyName: 'P72 Department Tenant',
  displayName: 'P72 Owner',
});
const member = await request('/auth/register', 'POST', {
  username: `p72member_${suffix}`,
  email: memberEmail,
  password: 'Test123456',
  companyName: 'P72 Member Home',
  displayName: 'P72 Member',
});
const tenant = owner.workspaces[0].id;
const invite = await request('/tenants/members/invitations', 'POST', {
  email: memberEmail,
  role: 'MEMBER',
}, owner.accessToken, tenant);
await request('/tenants/members/invitations/accept', 'POST', {
  token: invite.invitationToken,
}, member.accessToken);
const members = await request('/tenants/members', 'GET', undefined, owner.accessToken, tenant);
const memberRow = members.find((row) => row.email === memberEmail);
const department = await request('/tenants/departments', 'POST', {
  name: 'Quality Dept',
  sortOrder: 10,
}, owner.accessToken, tenant);
await request(`/tenants/members/${memberRow.id}/department`, 'PUT', {
  departmentId: department.id,
}, owner.accessToken, tenant);
const kb = await request('/knowledge-bases', 'POST', {
  name: 'Quality Policy KB',
  description: 'department acl e2e',
  visibility: 'DEPARTMENT',
  departmentIds: [department.id],
  chunkSize: 512,
  chunkOverlap: 64,
}, owner.accessToken, tenant);
fs.writeFileSync('target/p72-seed.json', JSON.stringify({
  tenant,
  ownerEmail,
  memberEmail,
  memberRowId: memberRow.id,
  departmentId: department.id,
  kbId: kb.id,
  kbName: kb.name,
}, null, 2));
console.log(JSON.stringify({ tenant, ownerEmail, memberEmail, departmentId: department.id, kbId: kb.id }));
