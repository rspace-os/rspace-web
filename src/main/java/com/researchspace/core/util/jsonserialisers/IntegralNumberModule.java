package com.researchspace.core.util.jsonserialisers;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.deser.std.NumberDeserializers;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.util.AccessPattern;
import java.io.IOException;
import java.math.BigDecimal;

/**
 * Rejects fractional JSON numbers such as {@code 2.9} for {@code byte}, {@code short}, {@code int}
 * and {@code long} targets and their wrappers (also as array or collection elements), which
 * Jackson's default {@code ACCEPT_FLOAT_AS_INT} silently truncates. Integral values written as
 * floats, such as {@code 1.0}, are still accepted. Other input (integers, strings, nulls) is
 * handled by Jackson's standard deserialisers.
 */
public class IntegralNumberModule extends SimpleModule {

  public IntegralNumberModule() {
    super(IntegralNumberModule.class.getSimpleName());
    addDeserializer(
        Byte.TYPE,
        new RejectFractions<>(new NumberDeserializers.ByteDeserializer(Byte.TYPE, (byte) 0)));
    addDeserializer(
        Byte.class,
        new RejectFractions<>(new NumberDeserializers.ByteDeserializer(Byte.class, null)));
    addDeserializer(
        Short.TYPE,
        new RejectFractions<>(new NumberDeserializers.ShortDeserializer(Short.TYPE, (short) 0)));
    addDeserializer(
        Short.class,
        new RejectFractions<>(new NumberDeserializers.ShortDeserializer(Short.class, null)));
    addDeserializer(
        Integer.TYPE,
        new RejectFractions<>(new NumberDeserializers.IntegerDeserializer(Integer.TYPE, 0)));
    addDeserializer(
        Integer.class,
        new RejectFractions<>(new NumberDeserializers.IntegerDeserializer(Integer.class, null)));
    addDeserializer(
        Long.TYPE, new RejectFractions<>(new NumberDeserializers.LongDeserializer(Long.TYPE, 0L)));
    addDeserializer(
        Long.class,
        new RejectFractions<>(new NumberDeserializers.LongDeserializer(Long.class, null)));
  }

  private static final class RejectFractions<T> extends JsonDeserializer<T> {

    private final JsonDeserializer<T> delegate;

    private RejectFractions(JsonDeserializer<T> delegate) {
      this.delegate = delegate;
    }

    @Override
    public T deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
      if (p.hasToken(JsonToken.VALUE_NUMBER_FLOAT)) {
        BigDecimal value = p.getDecimalValue();
        if (value.stripTrailingZeros().scale() > 0) {
          throw ctxt.weirdNumberException(
              value, handledType(), "fractional value cannot be used for an integer");
        }
      }
      return delegate.deserialize(p, ctxt);
    }

    @Override
    public Class<?> handledType() {
      return delegate.handledType();
    }

    @Override
    public T getNullValue(DeserializationContext ctxt) throws JsonMappingException {
      return delegate.getNullValue(ctxt);
    }

    @Override
    public AccessPattern getNullAccessPattern() {
      return delegate.getNullAccessPattern();
    }

    @Override
    public Object getEmptyValue(DeserializationContext ctxt) throws JsonMappingException {
      return delegate.getEmptyValue(ctxt);
    }
  }
}
