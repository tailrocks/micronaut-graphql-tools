package example;

import io.micronaut.core.convert.ConversionContext;
import io.micronaut.core.convert.TypeConverter;
import jakarta.inject.Singleton;

import java.util.Map;
import java.util.Optional;

@Singleton
public class PointConverter implements TypeConverter<Map, Point> {

    @Override
    public Optional<Point> convert(Map values, Class<Point> targetType, ConversionContext context) {
        return Optional.of(new Point(((Number) values.get("x")).doubleValue() * 10,
                ((Number) values.get("y")).doubleValue() * 10));
    }

}
