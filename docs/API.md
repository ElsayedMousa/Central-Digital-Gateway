# REST API — البوابة الرقمية المركزية  (v1)

Base URL: `https://<host>/api/v1`   ·   JSON UTF-8   ·   Auth header: `Authorization: Bearer <token>`
Errors: `HTTP status` + `{"error":{"code":"snake_case","message":"رسالة بالعربية"}}`.
Statuses are Arabic strings: `قيد المراجعة` `مقبول` `مرفوض` `مفتوح` `تم الرد` `مغلق` `نشط` `قيد التفاوض` `منتهي`. Timestamps = epoch millis.
Roles: `graduate` · `company` · `institute` (المعهد / الإدارة) · `admin` (مدير النظام).

## Public
| Method & path | Body → Response |
|---|---|
| `GET /health` | → `{"status":"ok","version":"1.0.0"}` |
| `GET /institute` | → `{nameAr,nameEn,city,website}` |
| `POST /auth/register` | `{name,email,password,role:"graduate"\|"company"}` → **201** `{token,expiresAt,user}` (409 `email_taken`, 400 `weak_password`) |
| `POST /auth/login` | `{email,password,role?}` → `{token,expiresAt,user}` · 401 `bad_credentials` · 403 `role_mismatch` / `suspended` · 429 `locked` |
| `POST /auth/forgot` | `{email}` → **202** `{sent:true}` (always, no user enumeration; `devCode` only if `DEV_EXPOSE_RESET_CODE=true`) |
| `POST /auth/verify-code` | `{email,code}` → `{resetToken}` (max 5 attempts, 10 min) |
| `POST /auth/reset` | `{resetToken,newPassword}` → 204 (revokes all sessions) |

Password policy: 8–128 chars, at least one letter and one digit.

## Account (authenticated)
| | |
|---|---|
| `POST /auth/logout` | 204 |
| `PUT /me/password` | `{current,new}` → 204 (other sessions revoked) |
| `GET /me` · `PUT /me` | `{name,phone,major,year,skills,cv,cvFile,field,loc,desc}` → user (graduate fields / company fields are role-specific) |
| `PUT /me/avatar` | raw bytes, `Content-Type: image/jpeg\|png\|webp`, ≤ 2 MB, magic bytes verified → `{avatarVersion}` |
| `DELETE /me/avatar` | 204 |
| `GET /users/{id}/avatar` | image bytes · 404 if none |
| `GET /bootstrap` | role-filtered snapshot: `me, users, jobs, applications, notifications, documents, suggestions, messages, tickets, feedback, initiatives(partCount), partners, announcements, enrollments, usage, institute` |

## Business endpoints
| | |
|---|---|
| `POST /jobs` `{title,desc,loc,skills}` | company **approved by the institute** (or admin with `companyId`) → 201; 403 `company_not_verified` |
| `PUT /jobs/{id}` · `DELETE /jobs/{id}` | owner company / admin |
| `POST /applications` `{jobId,files:[{label,name,fileId?}]}` | graduate → 201; 409 `already_applied` |
| `PUT /applications/{id}/status` `{status:"مقبول"\|"مرفوض"}` | the job's company / admin |
| `DELETE /applications/{id}` | owner, only while pending (409 `not_pending`) |
| `POST /documents` `{type,files}` | **verified** graduate (403 `not_verified`) → 201 |
| `PUT /documents/{id}/status` `{status}` | **institute** / admin |
| `DELETE /documents/{id}` | owner, pending only |
| `POST /suggestions` `{text,file}` · `PUT /suggestions/{id}/reply` `{reply}` | any user / institute+admin |
| `POST /tickets` `{type,text,file}` | any user; `type ∈ دعم فني, بلاغ فني, بلاغ إداري, استفسار` |
| `PUT /tickets/{id}/reply` `{reply}` · `PUT /tickets/{id}/close` | admin |
| `POST /feedback` `{applicationId,score:1..5,text}` | company that owns an **accepted** application (409 `already_rated`) |
| `POST /initiatives` `{kind,cat,title,desc,date}` | company / institute / admin |
| `DELETE /initiatives/{id}` | institute / admin |
| `POST /initiatives/{id}/join` · `/leave` | graduate / company |
| `POST /partners` `{name,kind,field,contact}` · `PUT /partners/{id}/status` · `DELETE /partners/{id}` | institute / admin |
| `POST /announcements` `{title,body,audience:"all"\|"graduate"\|"company"}` · `DELETE /announcements/{id}` | institute / admin; audience is notified |
| `PUT /institute/graduates/{id}/verify` `{verified}` | institute / admin — graduate verification |
| `PUT /institute/companies/{id}/approval` `{approved}` | institute / admin — company approval |
| `PUT /institute/graduates/{id}` `{name,phone,major,year,skills}` | institute / admin |
| `POST /notifications/read-all` · `POST /notifications/{id}/read` · `DELETE /notifications/{id}` · `DELETE /notifications` | owner |
| `POST /enrollments` `{perkId:"p1"\|"p2"\|"p3"}` | graduate with profile completeness ≥ 80% |
| `POST /usage` `{key}` → `{usage:{key:count}}` | feeds "الخدمات الأكثر استخدامًا" |
| `POST /assistant` `{text}` → `{reply,ticketId?}` | unknown questions become an "استفسار" ticket |
| `POST /messages` `{to,text}` · `GET /messages?with={id}` | private; graduate↔company only with an application between them; anyone↔institute/admin |
| `POST /files` raw body + header `X-File-Name` (URL-encoded) → `{id,name,size,mime}` | pdf/doc/docx/jpg/png ≤ 5 MB, magic bytes verified |
| `GET /files/{id}` | owner, the company the file was applied to, institute (documents), admin |
| `PUT /admin/users/{id}` `{role?,suspended?}` · `DELETE /admin/users/{id}` · `GET /admin/audit?limit=` | admin only |

Notifications are created **only by the server** (as side effects); clients cannot create or send them.

## Example
```bash
TOKEN=$(curl -s -X POST $BASE/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"grad@gateway.test","password":"Grad@2026","role":"graduate"}' | jq -r .token)
curl -s $BASE/bootstrap -H "Authorization: Bearer $TOKEN" | jq '.me.name, (.jobs|length)'
curl -s -X POST $BASE/usage -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' -d '{"key":"jobs"}'
```
