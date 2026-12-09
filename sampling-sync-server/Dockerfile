FROM node:22-alpine

WORKDIR /app
COPY server.mjs ./

# als unprivilegierter Nutzer laufen lassen
USER node

ENV NODE_ENV=production \
    PORT=8080 \
    DATA_DIR=/data

EXPOSE 8080
VOLUME ["/data"]

CMD ["node", "server.mjs"]
