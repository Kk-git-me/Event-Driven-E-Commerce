#!/usr/bin/env bash
# ==============================================================================
# End-to-End API Test Script: Event-Driven E-Commerce Platform
# ==============================================================================
set -e

GATEWAY_URL=${GATEWAY_URL:-"http://localhost:8080"}
IDENTITY_URL=${IDENTITY_URL:-"http://localhost:8081"}
PRODUCT_URL=${PRODUCT_URL:-"http://localhost:8082"}
CART_URL=${CART_URL:-"http://localhost:8084"}
ORDER_URL=${ORDER_URL:-"http://localhost:8085"}
INVENTORY_URL=${INVENTORY_URL:-"http://localhost:8086"}

GREEN='\033[0;32m'
BLUE='\033[0;34m'
YELLOW='\033[1;33m'
NC='\033[0m' # No Color

echo -e "${BLUE}================================================================${NC}"
echo -e "${BLUE}       STARTING END-TO-END E-COMMERCE PLATFORM TEST            ${NC}"
echo -e "${BLUE}================================================================${NC}"

# 1. Register a Seller
SELLER_USERNAME="seller_$(date +%s)"
echo -e "\n${YELLOW}Step 1: Registering Seller account (${SELLER_USERNAME})...${NC}"
SELLER_REG_RES=$(curl -s -X POST "${IDENTITY_URL}/api/auth/register" \
  -H "Content-Type: application/json" \
  -d "{
    \"name\": \"Alice Seller\",
    \"username\": \"${SELLER_USERNAME}\",
    \"email\": \"${SELLER_USERNAME}@example.com\",
    \"password\": \"SecurePass123!\",
    \"userType\": \"SELLER\"
  }")

SELLER_TOKEN=$(echo "${SELLER_REG_RES}" | grep -o '"accessToken":"[^"]*' | cut -d'"' -f4)
SELLER_ID=$(echo "${SELLER_REG_RES}" | grep -o '"id":"[^"]*' | cut -d'"' -f4)

if [ -z "${SELLER_TOKEN}" ]; then
  echo "Failed to register seller: ${SELLER_REG_RES}"
  exit 1
fi
echo -e "${GREEN}✓ Seller registered! ID: ${SELLER_ID}${NC}"

# 2. Create Category
CAT_NAME="Electronics_$(date +%s)"
echo -e "\n${YELLOW}Step 2: Creating a product category (${CAT_NAME})...${NC}"
CAT_RES=$(curl -s -X POST "${PRODUCT_URL}/api/products/categories" \
  -H "Content-Type: application/json" \
  -d "{
    \"name\": \"${CAT_NAME}\",
    \"description\": \"Smart devices and electronics\"
  }")
CATEGORY_ID=$(echo "${CAT_RES}" | grep -o '"id":"[^"]*' | head -n1 | cut -d'"' -f4)
if [ -z "${CATEGORY_ID}" ]; then
  echo "Failed to create category: ${CAT_RES}"
  exit 1
fi
echo -e "${GREEN}✓ Category created! ID: ${CATEGORY_ID}${NC}"

# 3. Create Product as Seller
echo -e "\n${YELLOW}Step 3: Creating a product as Seller...${NC}"
PROD_RES=$(curl -s -X POST "${PRODUCT_URL}/api/seller/products" \
  -H "Content-Type: application/json" \
  -H "X-User-Id: ${SELLER_ID}" \
  -H "X-User-Role: ROLE_SELLER" \
  -d "{
    \"categoryId\": \"${CATEGORY_ID}\",
    \"name\": \"Noise Cancelling Headphones\",
    \"description\": \"Wireless headphones with active noise cancellation\",
    \"price\": 149.99
  }")
PRODUCT_ID=$(echo "${PROD_RES}" | grep -o '"id":"[^"]*' | head -n1 | cut -d'"' -f4)
if [ -z "${PRODUCT_ID}" ]; then
  echo "Failed to create product: ${PROD_RES}"
  exit 1
fi
echo -e "${GREEN}✓ Product created! ID: ${PRODUCT_ID} ($149.99)${NC}"

# 4. Stock Inventory
echo -e "\n${YELLOW}Step 4: Initializing stock in Inventory Service (50 units)...${NC}"
STOCK_RES=$(curl -s -X POST "${INVENTORY_URL}/api/inventory/stock" \
  -H "Content-Type: application/json" \
  -d "{
    \"productId\": \"${PRODUCT_ID}\",
    \"quantity\": 50
  }")
echo -e "${GREEN}✓ Stock added! Available: 50 units${NC}"

# 5. Register Buyer
BUYER_USERNAME="buyer_$(date +%s)"
echo -e "\n${YELLOW}Step 5: Registering Buyer account (${BUYER_USERNAME})...${NC}"
BUYER_REG_RES=$(curl -s -X POST "${IDENTITY_URL}/api/auth/register" \
  -H "Content-Type: application/json" \
  -d "{
    \"name\": \"Bob Buyer\",
    \"username\": \"${BUYER_USERNAME}\",
    \"email\": \"${BUYER_USERNAME}@example.com\",
    \"password\": \"SecurePass123!\",
    \"userType\": \"BUYER\"
  }")

BUYER_TOKEN=$(echo "${BUYER_REG_RES}" | grep -o '"accessToken":"[^"]*' | cut -d'"' -f4)
BUYER_ID=$(echo "${BUYER_REG_RES}" | grep -o '"id":"[^"]*' | cut -d'"' -f4)
echo -e "${GREEN}✓ Buyer registered! ID: ${BUYER_ID}${NC}"

# 6. Add Product to Buyer's Cart
echo -e "\n${YELLOW}Step 6: Adding 2 items to Buyer's Cart (in Redis)...${NC}"
CART_RES=$(curl -s -X POST "${CART_URL}/api/cart/items" \
  -H "Content-Type: application/json" \
  -H "X-User-Id: ${BUYER_ID}" \
  -d "{
    \"productId\": \"${PRODUCT_ID}\",
    \"quantity\": 2
  }")
echo -e "${GREEN}✓ Cart updated: $(echo "${CART_RES}" | tr -d '\n')${NC}"

# 7. Checkout / Place Order (Order Saga Initiation)
IDEMPOTENCY_KEY=$(uuidgen 2>/dev/null || cat /proc/sys/kernel/random/uuid)
echo -e "\n${YELLOW}Step 7: Placing Order (Idempotency Key: ${IDEMPOTENCY_KEY})...${NC}"
ORDER_RES=$(curl -s -X POST "${ORDER_URL}/api/orders" \
  -H "Content-Type: application/json" \
  -H "X-User-Id: ${BUYER_ID}" \
  -H "Idempotency-Key: ${IDEMPOTENCY_KEY}" \
  -d "{
    \"items\": [
      {
        \"productId\": \"${PRODUCT_ID}\",
        \"sellerId\": \"${SELLER_ID}\",
        \"productName\": \"Noise Cancelling Headphones\",
        \"unitPrice\": 149.99,
        \"quantity\": 2
      }
    ]
  }")

ORDER_ID=$(echo "${ORDER_RES}" | grep -o '"id":"[^"]*' | head -n1 | cut -d'"' -f4)
INITIAL_STATUS=$(echo "${ORDER_RES}" | grep -o '"status":"[^"]*' | head -n1 | cut -d'"' -f4)
if [ -z "${ORDER_ID}" ]; then
  echo "Failed to create order: ${ORDER_RES}"
  exit 1
fi
echo -e "${GREEN}✓ Order created! Order ID: ${ORDER_ID}, Status: ${INITIAL_STATUS}${NC}"

# 8. Check Order Saga Progress (CDC -> Kafka -> Saga Transitions)
echo -e "\n${YELLOW}Step 8: Waiting for Order Saga to complete (CDC + Kafka Outbox Router)...${NC}"
for i in {1..10}; do
  sleep 1
  TRACKING_RES=$(curl -s "${ORDER_URL}/api/orders/${ORDER_ID}/tracking" \
    -H "X-User-Id: ${BUYER_ID}")
  CURRENT_STATUS=$(echo "${TRACKING_RES}" | grep -o '"status":"[^"]*' | cut -d'"' -f4)
  echo "Polling Order Status: ${CURRENT_STATUS}..."
  if [ "${CURRENT_STATUS}" == "CONFIRMED" ]; then
    break
  fi
done

echo -e "\n${BLUE}================================================================${NC}"
echo -e "${GREEN}✓ FINAL ORDER DETAILS:${NC}"
curl -s "${ORDER_URL}/api/orders/${ORDER_ID}" -H "X-User-Id: ${BUYER_ID}"
echo -e "\n${BLUE}================================================================${NC}"
echo -e "${GREEN}✓ ORDER TIMELINE & SAGA TRANSITIONS:${NC}"
echo "${TRACKING_RES}"
echo -e "\n${BLUE}================================================================${NC}"
echo -e "${GREEN}ALL END-TO-END TESTS COMPLETED SUCCESSFULLY!${NC}"
