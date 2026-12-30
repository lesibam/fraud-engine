// Kafka Consumer Validation Script
// Validates messages produced by k6 load test against fraud engine

import { Kafka } from 'kafkajs';

// Kafka connection configuration
const kafka = new Kafka({
  brokers: ['localhost:9092'],
  clientId: 'fraud-engine-validation',
});

// Topic to consume from
const topic = 'fraud-events';

// Consume timeout in milliseconds
const TIMEOUT_MS = 30000; // 30 seconds

async function consumeMessages() {
  const consumer = kafka.consumer({ groupId: 'fraud-validation-group' });
  
  try {
    // Connect to Kafka
    await consumer.connect();
    
    // Subscribe to the topic
    await consumer.subscribe({ topic });
    
    console.log(`🔍 Starting consumption from topic: ${topic}`);
    console.log(`👥 Consumer group: fraud-validation-group`);
    console.log('⏳ Waiting for messages...\n');
    
    // Start consumption
    await consumer.run({
      eachMessage: async ({ message, partition, offset }) => {
        try {
          const value = message.value.toString();
          const key = message.key?.toString() || 'null';
          
          // Parse the JSON message
          let parsedMessage;
          try {
            parsedMessage = JSON.parse(value);
          } catch (e) {
            console.error(`❌ Failed to parse message at offset ${offset}:`);
            console.error(`   Raw value: ${value.substring(0, 200)}`);
            return;
          }
          
          // Validate required fields
          const requiredFields = [
            'transactionId', 'fraudScore', 'decision', 
            'customerId', 'amount', 'currency'
          ];
          
          const missingFields = requiredFields.filter(
            field => !parsedMessage[field]
          );
          
          if (missingFields.length > 0) {
            console.error(`❌ Message at offset ${offset} missing fields: ${missingFields.join(', ')}`);
            console.error(`   Key: ${key}`);
            return;
          }
          
          // Validate fraud score range
          const fraudScore = parsedMessage.fraudScore;
          if (fraudScore < 0 || fraudScore > 100) {
            console.error(`❌ Invalid fraud score at offset ${offset}: ${fraudScore}`);
            return;
          }
          
          // Validate decision values
          const validDecisions = ['ALLOW', 'REVIEW', 'BLOCK'];
          if (!validDecisions.includes(parsedMessage.decision)) {
            console.error(`❌ Invalid decision at offset ${offset}: ${parsedMessage.decision}`);
            return;
          }
          
          // Log successful message
          console.log(`✅ Message ${offset}:`);
          console.log(`   📋 transactionId: ${parsedMessage.transactionId}`);
          console.log(`   📊 fraudScore: ${fraudScore}`);
          console.log(`   🎯 decision: ${parsedMessage.decision}`);
          console.log(`   💰 amount: ${parsedMessage.amount} ${parsedMessage.currency}`);
          console.log(`   👤 customerId: ${parsedMessage.customerId}`);
          console.log(`   📍 partition: ${partition}`);
          
        } catch (error) {
          console.error(`❌ Error processing message at offset ${offset}:`, error.message);
        }
      },
    });
    
    // Wait for messages within timeout period
    await new Promise(resolve => setTimeout(resolve, TIMEOUT_MS));
    
    console.log(`\n⏱️ Timeout reached: ${TIMEOUT_MS/1000}s`);
    console.log('🔚 Closing consumer...');
    
    // Stop consumption
    await consumer.stop();
    
    // Disconnect
    await consumer.disconnect();
    
    console.log('✅ Consumer closed successfully');
    
  } catch (error) {
    console.error('❌ Consumer error:', error);
    await consumer.stop();
    await consumer.disconnect();
    process.exit(1);
  }
}

// Run the consumer
consumeMessages().catch(console.error);
