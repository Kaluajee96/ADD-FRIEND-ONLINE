FROM node:22-alpine
WORKDIR /app
COPY package.json ./
RUN npm install --omit=dev
COPY server.js ./
ENV HOST=0.0.0.0 DB_PATH=/data/friend.db
VOLUME /data
EXPOSE 8080
CMD ["node","server.js"]
