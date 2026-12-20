FROM node:22-alpine
WORKDIR /app
COPY package*.json ./
RUN npm ci --omit=dev
COPY tsconfig.json ./
COPY src ./src
RUN npm install -D typescript @types/node @types/express @types/cors @types/bcryptjs @types/jsonwebtoken @types/nodemailer && npm run build
EXPOSE 3000
CMD ["node", "dist/index.js"]
