# Build from the web folder: docker build -f customer/Dockerfile .
FROM node:22-alpine AS build
WORKDIR /build
COPY package.json package-lock.json tsconfig.base.json ./
COPY shared/package.json shared/
COPY customer/package.json customer/
RUN npm ci
COPY shared shared
COPY customer customer
RUN npm run build -w customer

FROM nginxinc/nginx-unprivileged:1.29-alpine
ENV BACKEND_URL=http://backend:8080 NGINX_ENTRYPOINT_LOCAL_RESOLVERS=1
COPY customer/docker/nginx.conf.template /etc/nginx/templates/default.conf.template
COPY customer/docker/proxy.inc customer/docker/security.inc /etc/nginx/
COPY customer/docker/write-config.sh /docker-entrypoint.d/40-write-config.sh
COPY --from=build --chown=nginx /build/customer/dist /usr/share/nginx/html
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s CMD wget -q -O /dev/null http://localhost:8080/health || exit 1
