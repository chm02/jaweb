FROM node:22-alpine AS build
WORKDIR /app
COPY package*.json ./
RUN npm ci
COPY . .
RUN npm run build

FROM nginxinc/nginx-unprivileged:1.28-alpine
RUN rm -f /etc/nginx/conf.d/*.conf /etc/nginx/templates/*.template
COPY nginx/default.conf.template /etc/nginx/jaweb/default.conf.template
COPY nginx/19-jaweb-config.sh /docker-entrypoint.d/19-jaweb-config.sh
COPY --from=build /app/dist /usr/share/nginx/html
RUN chmod 755 /docker-entrypoint.d/19-jaweb-config.sh
ENV PORT=8080 \
    API_PROXY_URL=http://backend:8080 \
    DNS_RESOLVER=127.0.0.11
EXPOSE 8080
